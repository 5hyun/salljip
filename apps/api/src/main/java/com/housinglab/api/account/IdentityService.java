package com.housinglab.api.account;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

/**
 * 휴대폰 본인인증(PASS 등).
 *
 * <ol>
 *   <li>서버가 추측 불가능한 인증 번호를 만들어 요청자(회원)·용도(가입/비밀번호 찾기)에 묶어 둔다.</li>
 *   <li>브라우저는 그 번호로 포트원 인증창을 연다.</li>
 *   <li>끝나면 서버가 번호를 한 번만 소비하고(30분 이내), 포트원에 직접 결과를 조회한다.</li>
 *   <li>CI는 HMAC 해시로만, 나이는 만 14세 이상 여부만 저장한다. 같은 사람이 다른 계정으로 인증하면 거절.</li>
 * </ol>
 */
@Service
public class IdentityService {
  private static final Logger log = LoggerFactory.getLogger(IdentityService.class);
  static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");
  static final int MIN_AGE = 14;

  private final AccountSettings settings;
  private final JdbcTemplate jdbc;
  private final PortOneIdentityClient portone;
  private final Clock clock;

  @org.springframework.beans.factory.annotation.Autowired
  public IdentityService(AccountSettings settings, JdbcTemplate jdbc, PortOneIdentityClient portone) {
    this(settings, jdbc, portone, Clock.systemUTC());
  }

  IdentityService(AccountSettings settings, JdbcTemplate jdbc, PortOneIdentityClient portone, Clock clock) {
    this.settings = settings;
    this.jdbc = jdbc;
    this.portone = portone;
    this.clock = clock;
  }

  public enum Purpose { SIGNUP, RESET }

  public boolean enabled() { return settings.identityEnabled(); }

  /** 만 나이(한국 날짜 기준). 생일 당일부터 한 살 더. */
  static boolean atLeast(LocalDate birthDate, LocalDate today, int years) {
    return !birthDate.plusYears(years).isAfter(today);
  }

  String ciHash(String ci) {
    return Crypto.hmac(settings.sessionSecret, "CI:" + ci);
  }

  public boolean verified(String userId) {
    return Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM identity_verifications WHERE user_id = ?::uuid)", Boolean.class, userId));
  }

  /** 인증 번호 발급. 가입 인증은 로그인한 회원에게만, 비밀번호 찾기는 로그인 없이. */
  public String start(Purpose purpose, String userIdOrNull) {
    requireEnabled();
    String id = "idv-" + Crypto.randomToken();
    jdbc.update("INSERT INTO identity_verification_requests(id, user_id, purpose) VALUES (?, ?::uuid, ?)", id, userIdOrNull, purpose.name());
    return id;
  }

  /** 발급한 번호인지, 같은 용도·요청자인지, 30분 안인지 확인하고 한 번만 쓰게 표시. */
  void consume(String id, Purpose purpose, String userIdOrNull) {
    if (id == null || id.length() > 80) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "본인인증 번호가 올바르지 않아요.");
    int n = userIdOrNull == null
        ? jdbc.update("""
            UPDATE identity_verification_requests SET used_at = now()
             WHERE id = ? AND purpose = ? AND user_id IS NULL AND used_at IS NULL AND created_at > now() - interval '30 minutes'""", id, purpose.name())
        : jdbc.update("""
            UPDATE identity_verification_requests SET used_at = now()
             WHERE id = ? AND purpose = ? AND user_id = ?::uuid AND used_at IS NULL AND created_at > now() - interval '30 minutes'""",
            id, purpose.name(), userIdOrNull);
    if (n != 1) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "본인인증이 만료됐거나 이미 쓴 요청이에요. 처음부터 다시 해 주세요.");
  }

  PortOneIdentityClient.Verified lookup(String id) {
    try {
      return portone.fetch(id);
    } catch (PortOneIdentityClient.Failed e) {
      log.warn("본인인증 확인 실패: {}", e.getMessage());
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage());
    }
  }

  /** 가입 본인인증 완료. 이미 인증한 회원이면 그대로 성공. */
  public void completeSignup(String userId, String identityVerificationId) {
    requireEnabled();
    if (verified(userId)) return;
    consume(identityVerificationId, Purpose.SIGNUP, userId);
    var v = lookup(identityVerificationId);
    if (!atLeast(v.birthDate(), LocalDate.now(clock.withZone(SEOUL)), MIN_AGE))
      throw new ResponseStatusException(HttpStatus.FORBIDDEN, "만 14세 이상만 가입할 수 있어요.");
    String hash = ciHash(v.ci());
    try {
      jdbc.update("INSERT INTO identity_verifications(user_id, ci_hash, over_14) VALUES (?::uuid, ?, TRUE)", userId, hash);
    } catch (DuplicateKeyException e) {
      // 한 사람 한 계정. 어떤 계정인지는 알려 주지 않는다.
      throw new ResponseStatusException(HttpStatus.CONFLICT, "이미 다른 계정으로 본인인증을 했어요. 그 계정으로 로그인해 주세요.");
    }
  }

  /** 비밀번호 찾기: 본인인증한 사람의 계정 번호. 인증 기록이 없으면 빈 값. */
  public Optional<String> userForReset(String identityVerificationId) {
    requireEnabled();
    consume(identityVerificationId, Purpose.RESET, null);
    var v = lookup(identityVerificationId);
    return jdbc.queryForList("SELECT user_id::text FROM identity_verifications WHERE ci_hash = ?", String.class, ciHash(v.ci())).stream().findFirst();
  }

  private void requireEnabled() {
    if (!enabled()) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "본인인증은 아직 준비 중이에요.");
  }
}
