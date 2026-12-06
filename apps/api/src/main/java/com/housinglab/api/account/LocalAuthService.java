package com.housinglab.api.account;

import static com.housinglab.api.account.AccountModels.*;

import com.housinglab.api.account.AccountSettings.Provider;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

/**
 * 아이디·비밀번호 로그인.
 *
 * <ul>
 *   <li>아이디는 저장하지 않는다. HMAC(SESSION_SECRET, "LOCAL:" + 소문자 아이디)만 app_users.subject_hash에 둔다.</li>
 *   <li>비밀번호는 {@link PasswordHasher}(Argon2id + salt + pepper)로만 저장한다.</li>
 *   <li>실패 메시지는 "아이디 또는 비밀번호"로 뭉뚱그리고, 없는 아이디도 같은 해시 계산을 거쳐 응답 시간으로 구분되지 않게 한다.</li>
 *   <li>계정별로 5번 연속 실패하면 1분부터 두 배씩(최대 60분) 잠근다. IP를 바꿔 가며 시도해도 막힌다.</li>
 * </ul>
 */
@Service
public class LocalAuthService {
  static final Pattern USERNAME = Pattern.compile("[a-z0-9_]{4,20}");
  static final int PASSWORD_MIN = 10;
  static final int PASSWORD_MAX = 64;
  static final int LOCK_AFTER = 5;
  static final Duration MAX_LOCK = Duration.ofMinutes(60);
  static final String BAD_LOGIN = "아이디 또는 비밀번호가 맞지 않아요.";

  /** 흔히 털리는 비밀번호(일부). 길이 규칙을 통과하는 것 위주. */
  static final Set<String> COMMON = Set.of("1234567890", "0123456789", "12345678910", "qwertyuiop", "qwerty1234", "qwer1234!!", "password12",
      "password123", "password1!", "passw0rd12", "1q2w3e4r5t", "1q2w3e4r!!", "q1w2e3r4t5", "asdfghjkl1", "zxcvbnm123", "iloveyou12",
      "abcd123456", "abc1234567", "a123456789", "admin12345", "welcome123", "11111111111", "0000000000", "1111111111", "aaaaaaaaaa",
      "qwertyuiop1", "123qweasd!", "1qaz2wsx3edc", "dragon1234", "sunshine12", "football12", "baseball12", "princess12", "letmein123",
      "monkey1234", "superman12", "trustno1234", "starwars12", "computer12", "whatever12", "michael123", "korea12345", "seoul12345",
      "sarang1234", "dkssudgktpdy", "gkswnsgud12", "wlqrhdwl12", "apt1234567", "home123456");

  private final AccountSettings settings;
  private final AccountRepository repository;
  private final JdbcTemplate jdbc;
  private final TransactionTemplate tx;
  private final PasswordHasher hasher;
  private final Clock clock;

  @org.springframework.beans.factory.annotation.Autowired
  public LocalAuthService(AccountSettings settings, AccountRepository repository, JdbcTemplate jdbc, TransactionTemplate tx) {
    this(settings, repository, jdbc, tx, new PasswordHasher(settings.passwordPepper, settings.passwordPepperPrevious), Clock.systemUTC());
  }

  LocalAuthService(AccountSettings settings, AccountRepository repository, JdbcTemplate jdbc, TransactionTemplate tx, PasswordHasher hasher, Clock clock) {
    this.settings = settings;
    this.repository = repository;
    this.jdbc = jdbc;
    this.tx = tx;
    this.hasher = hasher;
    this.clock = clock;
  }

  public boolean enabled() { return hasher.enabled(); }

  // ---------------------------------------------------------------- 규칙(테스트 대상)

  static String normalizeUsername(String username) {
    String u = username == null ? "" : username.trim().toLowerCase(Locale.ROOT);
    if (!USERNAME.matcher(u).matches()) throw new IllegalArgumentException("아이디는 영문 소문자·숫자·밑줄(_) 4~20자로 정해 주세요.");
    return u;
  }

  /** NIST SP 800-63B 방식: 조합 규칙 대신 길이 + 흔한 비밀번호 차단 + 아이디 포함 금지. */
  static void checkPassword(String username, String password) {
    if (password == null) throw new IllegalArgumentException("비밀번호를 입력해 주세요.");
    String normalized = java.text.Normalizer.normalize(password, java.text.Normalizer.Form.NFKC);
    int length = normalized.codePointCount(0, normalized.length());
    if (length < PASSWORD_MIN) throw new IllegalArgumentException("비밀번호는 " + PASSWORD_MIN + "자 이상으로 정해 주세요.");
    if (length > PASSWORD_MAX) throw new IllegalArgumentException("비밀번호는 " + PASSWORD_MAX + "자까지 쓸 수 있어요.");
    String lower = normalized.toLowerCase(Locale.ROOT);
    if (username != null && !username.isEmpty() && lower.contains(username.toLowerCase(Locale.ROOT)))
      throw new IllegalArgumentException("비밀번호에 아이디를 넣을 수 없어요.");
    if (COMMON.contains(lower) || lower.chars().distinct().count() < 4)
      throw new IllegalArgumentException("너무 흔하거나 단순한 비밀번호예요. 다른 비밀번호를 정해 주세요.");
  }

  /** 연속 실패 n번째에 걸리는 잠금 시간. 5번째 1분, 6번째 2분 … 최대 60분. */
  static Duration lockFor(int failedCount) {
    if (failedCount < LOCK_AFTER) return Duration.ZERO;
    int exp = Math.min(failedCount - LOCK_AFTER, 6);
    Duration d = Duration.ofMinutes(1L << exp);
    return d.compareTo(MAX_LOCK) > 0 ? MAX_LOCK : d;
  }

  String subjectHash(String username) {
    return Crypto.hmac(settings.sessionSecret, Provider.LOCAL.name() + ":" + username);
  }

  // ---------------------------------------------------------------- 가입·로그인

  public User signup(String username, String password) {
    requireEnabled();
    String u = normalizeUsername(username);
    checkPassword(u, password);
    String subject = subjectHash(u);
    // 해시는 트랜잭션 밖에서(느린 계산 동안 DB 연결을 잡지 않게)
    String hash = hasher.hash(password);
    try {
      return tx.execute(status -> {
        var user = repository.create(Provider.LOCAL.name(), subject, AccountService.defaultNickname(null));
        jdbc.update("INSERT INTO local_credentials(user_id, password_hash) VALUES (?::uuid, ?)", user.id(), hash);
        return user;
      });
    } catch (DuplicateKeyException e) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "이미 쓰고 있는 아이디예요.");
    }
  }

  record Credential(String userId, String passwordHash, int failedCount, Instant lockedUntil) {}

  Optional<Credential> credential(String subjectHash) {
    return jdbc.query("""
        SELECT c.user_id::text, c.password_hash, c.failed_count, c.locked_until
          FROM app_users u JOIN local_credentials c ON c.user_id = u.id
         WHERE u.provider = 'LOCAL' AND u.subject_hash = ?""",
        (rs, i) -> new Credential(rs.getString(1), rs.getString(2), rs.getInt(3),
            rs.getTimestamp(4) == null ? null : rs.getTimestamp(4).toInstant()), subjectHash).stream().findFirst();
  }

  public User login(String username, String password) {
    requireEnabled();
    String u;
    try {
      u = normalizeUsername(username);
    } catch (IllegalArgumentException e) {
      u = "";
    }
    // 형식이 틀린 입력·너무 긴 비밀번호도 같은 경로(더미 해시)를 타게 한다.
    boolean wellFormed = !u.isEmpty() && password != null && !password.isEmpty() && password.length() <= PASSWORD_MAX * 2;
    var cred = wellFormed ? credential(subjectHash(u)) : Optional.<Credential>empty();
    Instant now = clock.instant();
    if (cred.isPresent() && cred.get().lockedUntil() != null && cred.get().lockedUntil().isAfter(now)) {
      hasher.verify(password == null ? "" : password, Optional.empty()); // 잠김 여부도 시간으로 새지 않게
      throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "로그인 실패가 많아 잠시 막아 두었어요. 잠시 뒤 다시 시도해 주세요.");
    }
    boolean ok = hasher.verify(wellFormed ? password : "x", cred.map(Credential::passwordHash));
    if (!ok || cred.isEmpty()) {
      cred.ifPresent(c -> recordFailure(c.userId(), now));
      throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, BAD_LOGIN);
    }
    var c = cred.get();
    if (hasher.needsRehash(c.passwordHash())) {
      jdbc.update("UPDATE local_credentials SET password_hash = ?, failed_count = 0, locked_until = NULL WHERE user_id = ?::uuid",
          hasher.hash(password), c.userId());
    } else if (c.failedCount() > 0 || c.lockedUntil() != null) {
      jdbc.update("UPDATE local_credentials SET failed_count = 0, locked_until = NULL WHERE user_id = ?::uuid", c.userId());
    }
    return repository.findById(c.userId()).orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, BAD_LOGIN));
  }

  /**
   * 본인인증으로 확인한 회원(userId)의 비밀번호를 바꾼다. 입력한 아이디가 그 회원 것이 아니면 거절(어느 쪽이 틀렸는지는 알려 주지 않음).
   * 바꾸면 잠금을 풀고, 모든 기기의 로그인을 끊는다.
   */
  public void resetPassword(Optional<String> verifiedUserId, String username, String newPassword) {
    requireEnabled();
    String u = normalizeUsername(username);
    checkPassword(u, newPassword);
    var cred = credential(subjectHash(u));
    if (verifiedUserId.isEmpty() || cred.isEmpty() || !cred.get().userId().equals(verifiedUserId.get()))
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "본인인증한 정보와 아이디가 맞지 않아요.");
    String hash = hasher.hash(newPassword);
    String userId = cred.get().userId();
    tx.executeWithoutResult(status -> {
      jdbc.update("""
          UPDATE local_credentials SET password_hash = ?, failed_count = 0, locked_until = NULL, password_changed_at = now()
           WHERE user_id = ?::uuid""", hash, userId);
      jdbc.update("DELETE FROM user_sessions WHERE user_id = ?::uuid", userId);
    });
  }

  void recordFailure(String userId, Instant now) {
    Integer count = jdbc.queryForObject(
        "UPDATE local_credentials SET failed_count = failed_count + 1 WHERE user_id = ?::uuid RETURNING failed_count", Integer.class, userId);
    Duration lock = lockFor(count == null ? 0 : count);
    if (!lock.isZero()) jdbc.update("UPDATE local_credentials SET locked_until = ? WHERE user_id = ?::uuid", Timestamp.from(now.plus(lock)), userId);
  }

  private void requireEnabled() {
    if (!hasher.enabled()) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "아이디 로그인은 아직 준비 중이에요.");
  }
}
