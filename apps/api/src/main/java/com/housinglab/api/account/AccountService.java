package com.housinglab.api.account;

import static com.housinglab.api.account.AccountModels.*;

import com.housinglab.api.account.AccountSettings.Provider;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AccountService {
  /** 대출 계산기 소득·자산은 로그인해도 저장하지 않는다. 저장 요청에 섞여 오면 거부한다. */
  static final Set<String> FORBIDDEN_KEYS = Set.of("income", "incomekrw", "applicantkrw", "spousekrw", "netassets", "netassetskrw",
      "assets", "salary", "annualincome", "existingloans", "monthlypaymentkrw");
  static final Pattern NICKNAME = Pattern.compile("[가-힣A-Za-z0-9_ ]{2,12}");
  private final AccountRepository repository;
  private final AccountSettings settings;
  private final JdbcTemplate jdbc;

  public AccountService(AccountRepository repository, AccountSettings settings, JdbcTemplate jdbc) {
    this.repository = repository;
    this.settings = settings;
    this.jdbc = jdbc;
  }

  /** 소셜 식별값은 HMAC 해시로만 저장. 처음이면 계정을 만들고(약관 동의 전 상태) 돌려준다. */
  public User loginOrCreate(Provider provider, SocialProfile profile) {
    String hash = Crypto.hmac(settings.sessionSecret, provider.name() + ":" + profile.subject());
    return repository.findBySubject(provider.name(), hash)
        .orElseGet(() -> repository.create(provider.name(), hash, defaultNickname(profile.nickname())));
  }

  static String defaultNickname(String fromProvider) {
    String n = fromProvider == null ? "" : fromProvider.replaceAll("[^가-힣A-Za-z0-9_ ]", "").trim();
    if (n.length() > 12) n = n.substring(0, 12);
    return NICKNAME.matcher(n).matches() ? n : "이웃" + (1000 + Math.abs(UUID.randomUUID().hashCode() % 9000));
  }

  static String validNickname(String nickname) {
    String n = nickname == null ? "" : nickname.trim();
    if (!NICKNAME.matcher(n).matches()) throw new IllegalArgumentException("닉네임은 한글·영문·숫자 2~12자로 정해 주세요.");
    if (n.contains("운영") || n.contains("관리자") || n.equals("탈퇴한 회원")) throw new IllegalArgumentException("쓸 수 없는 닉네임이에요.");
    return n;
  }

  public void agree(User user, AgreementRequest r) {
    if (!r.terms() || !r.privacy()) throw new IllegalArgumentException("이용약관과 개인정보 처리방침 동의가 필요해요.");
    repository.agree(user.id(), r.marketing(), validNickname(r.nickname() == null ? user.nickname() : r.nickname()));
  }

  public void updateSettings(User user, SettingsRequest r) {
    repository.updateSettings(user.id(), r, r.nickname() == null ? null : validNickname(r.nickname()));
  }

  public Optional<String> verifiedBuilding(String userId) {
    return jdbc.queryForList("SELECT building_id::text FROM complex_verifications WHERE user_id = ?::uuid AND status = 'APPROVED'", String.class, userId)
        .stream().findFirst();
  }

  static String uuid(String value) {
    try {
      return UUID.fromString(value).toString();
    } catch (RuntimeException e) {
      throw new IllegalArgumentException("단지 식별값이 올바르지 않아요.");
    }
  }

  public void addFavorite(User user, String buildingId) {
    if (repository.count("user_favorites", user.id()) >= 200) throw new IllegalArgumentException("관심 단지는 200곳까지 저장할 수 있어요.");
    repository.addFavorite(user.id(), uuid(buildingId));
  }

  public String addCompareList(User user, List<String> ids) {
    var unique = new LinkedHashSet<String>();
    for (var id : ids == null ? List.<String>of() : ids) unique.add(uuid(id));
    if (unique.size() < 2 || unique.size() > 3) throw new IllegalArgumentException("비교 목록은 단지 2~3곳이에요.");
    if (repository.count("user_compare_lists", user.id()) >= 50) throw new IllegalArgumentException("비교 목록은 50개까지 저장할 수 있어요.");
    return repository.addCompareList(user.id(), List.copyOf(unique));
  }

  public String saveResult(User user, SaveResultRequest r) {
    String kind = r.kind() == null ? "" : r.kind().toUpperCase();
    if (!kind.equals("THEN") && !kind.equals("COMPARE")) throw new IllegalArgumentException("저장할 수 있는 결과는 그때라면·비교 결과예요.");
    if (r.params() == null || r.params().isEmpty()) throw new IllegalArgumentException("저장할 조건이 비었어요.");
    rejectPersonalFinance(r.params());
    String json = AccountRepository.JSON.writeValueAsString(r.params());
    if (json.length() > 4000) throw new IllegalArgumentException("저장할 조건이 너무 커요.");
    String title = r.title() == null || r.title().isBlank() ? (kind.equals("THEN") ? "그때라면 결과" : "비교 결과") : r.title().trim();
    if (title.length() > 100) title = title.substring(0, 100);
    if (repository.count("user_saved_results", user.id()) >= 100) throw new IllegalArgumentException("저장한 결과는 100개까지예요.");
    return repository.saveResult(user.id(), kind, title, r.params());
  }

  static void rejectPersonalFinance(Map<String, ?> params) {
    for (var e : params.entrySet()) {
      if (FORBIDDEN_KEYS.contains(e.getKey().toLowerCase().replace("_", ""))) throw new IllegalArgumentException("소득·자산 정보는 저장하지 않아요.");
      if (e.getValue() instanceof Map<?, ?> nested) {
        @SuppressWarnings("unchecked") var m = (Map<String, ?>) nested;
        rejectPersonalFinance(m);
      }
    }
  }

  /** 이 기기에 모아 둔 관심 단지·비교 목록을 계정으로 합친다(이미 있는 것은 건너뜀). */
  @Transactional
  public Map<String, Integer> merge(User user, MergeRequest r) {
    int fav = 0;
    int lists = 0;
    for (var id : r.favorites() == null ? List.<String>of() : r.favorites().stream().limit(200).toList()) {
      try {
        addFavorite(user, id);
        fav++;
      } catch (IllegalArgumentException ignored) {
        // 잘못된 값은 건너뛴다
      }
    }
    var existing = repository.compareLists(user.id()).stream().map(c -> Set.copyOf(c.buildingIds())).toList();
    for (var ids : r.compareLists() == null ? List.<List<String>>of() : r.compareLists().stream().limit(20).toList()) {
      try {
        if (ids != null && existing.contains(Set.copyOf(ids))) continue;
        addCompareList(user, ids);
        lists++;
      } catch (IllegalArgumentException | NullPointerException ignored) {
        // 잘못된 목록은 건너뛴다
      }
    }
    return Map.of("favorites", fav, "compareLists", lists);
  }

  public DeletionPreview deletionPreview(User user) {
    return new DeletionPreview(repository.count("user_favorites", user.id()), repository.count("user_compare_lists", user.id()),
        repository.count("user_saved_results", user.id()), repository.count("user_notifications", user.id()),
        repository.countAuthored("community_posts", user.id()), repository.countAuthored("community_comments", user.id()),
        verifiedBuilding(user.id()).isPresent());
  }

  @Transactional
  public void delete(User user, CommunityFileCleaner cleaner) {
    cleaner.deletePendingFiles(user.id());
    repository.deleteUser(user.id());
  }

  /** 탈퇴 전에 검토 대기 중인 인증 서류 파일을 지우기 위한 연결점(커뮤니티 패키지가 구현). */
  public interface CommunityFileCleaner {
    void deletePendingFiles(String userId);
  }
}
