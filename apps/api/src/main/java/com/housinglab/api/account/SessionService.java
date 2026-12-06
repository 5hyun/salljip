package com.housinglab.api.account;

import static com.housinglab.api.account.AccountModels.*;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

/** 세션: 임의 토큰은 쿠키에만, DB에는 해시만. 30일, 하루 이상 지난 세션은 쓸 때마다 다시 30일로 늘린다. */
@Service
public class SessionService {
  public static final String COOKIE = "mp_session";
  private final AccountRepository repository;
  private final AccountSettings settings;
  private final Clock clock;

  @org.springframework.beans.factory.annotation.Autowired
  public SessionService(AccountRepository repository, AccountSettings settings) {
    this(repository, settings, Clock.systemUTC());
  }

  SessionService(AccountRepository repository, AccountSettings settings, Clock clock) {
    this.repository = repository;
    this.settings = settings;
    this.clock = clock;
  }

  Duration ttl() { return Duration.ofDays(settings.sessionDays); }

  public void start(String userId, HttpServletResponse response) {
    String token = Crypto.randomToken();
    repository.insertSession(Crypto.sha256(token), userId, clock.instant().plus(ttl()));
    response.addHeader("Set-Cookie", cookie(token, ttl()).toString());
  }

  /** 로그인할 때마다 새 토큰. 이전 세션 토큰은 지워 세션 고정 공격을 막는다. */
  public void rotate(HttpServletRequest request, HttpServletResponse response, String userId) {
    token(request).ifPresent(t -> repository.deleteSession(Crypto.sha256(t)));
    start(userId, response);
  }

  public void end(HttpServletRequest request, HttpServletResponse response) {
    token(request).ifPresent(t -> repository.deleteSession(Crypto.sha256(t)));
    response.addHeader("Set-Cookie", cookie("", Duration.ZERO).toString());
  }

  ResponseCookie cookie(String value, Duration maxAge) {
    return ResponseCookie.from(COOKIE, value).httpOnly(true).secure(settings.secureCookie()).sameSite("Lax").path("/").maxAge(maxAge).build();
  }

  static Optional<String> token(HttpServletRequest request) {
    if (request.getCookies() == null) return Optional.empty();
    for (var c : request.getCookies()) if (COOKIE.equals(c.getName()) && !c.getValue().isBlank()) return Optional.of(c.getValue());
    return Optional.empty();
  }

  public Optional<User> current(HttpServletRequest request) {
    var token = token(request);
    if (token.isEmpty()) return Optional.empty();
    String hash = Crypto.sha256(token.get());
    var row = repository.session(hash);
    Instant now = clock.instant();
    if (row.isEmpty() || row.get().expiresAt().isBefore(now)) return Optional.empty();
    if (row.get().expiresAt().isBefore(now.plus(ttl()).minus(Duration.ofDays(1)))) repository.extendSession(hash, now.plus(ttl()));
    return repository.findById(row.get().userId());
  }

  public User require(HttpServletRequest request) {
    return current(request).orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "로그인이 필요해요."));
  }

  /** 약관 동의까지 마친 회원만 저장할 수 있다. */
  public User requireAgreed(HttpServletRequest request) {
    var user = require(request);
    if (!user.agreed()) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "약관 동의를 마쳐 주세요.");
    return user;
  }

  @Scheduled(cron = "0 17 4 * * *", zone = "Asia/Seoul")
  void purge() {
    repository.purgeExpired();
  }
}
