package com.housinglab.api.account;

import static com.housinglab.api.account.AccountModels.*;

import com.housinglab.api.account.AccountSettings.Provider;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {
  private static final Logger log = LoggerFactory.getLogger(AuthController.class);
  private final AccountSettings settings;
  private final AccountRepository repository;
  private final AccountService accounts;
  private final SessionService sessions;
  private final SocialLoginClient social;
  private final RateLimiter limiter;
  private final LocalAuthService local;
  private final IdentityService identity;

  public AuthController(AccountSettings settings, AccountRepository repository, AccountService accounts, SessionService sessions,
      SocialLoginClient social, RateLimiter limiter, LocalAuthService local, IdentityService identity) {
    this.settings = settings;
    this.repository = repository;
    this.accounts = accounts;
    this.sessions = sessions;
    this.social = social;
    this.limiter = limiter;
    this.local = local;
    this.identity = identity;
  }

  @GetMapping("/providers")
  List<ProviderInfo> providers() {
    return List.of(
        new ProviderInfo("kakao", "카카오", settings.configured(Provider.KAKAO)),
        new ProviderInfo("naver", "네이버", settings.configured(Provider.NAVER)),
        new ProviderInfo("local", "아이디", local.enabled()),
        new ProviderInfo("dev", "개발용 로그인", settings.configured(Provider.DEV)));
  }

  @GetMapping("/me")
  Map<String, Object> me(HttpServletRequest request) {
    var user = sessions.current(request);
    if (user.isEmpty()) return Map.of("loggedIn", false);
    return Map.of("loggedIn", true, "user", user.get(), "verifiedBuildingId", accounts.verifiedBuilding(user.get().id()).orElse(""),
        "identityVerified", identity.verified(user.get().id()));
  }

  static Provider provider(String id) {
    return Arrays.stream(Provider.values()).filter(p -> p != Provider.DEV && p != Provider.LOCAL && p.name().equalsIgnoreCase(id)).findFirst()
        .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "지원하지 않는 로그인 방식이에요."));
  }

  /** 열린 리다이렉트 방지: 우리 사이트 안의 경로만 받는다. */
  static String safeReturnTo(String returnTo) {
    if (returnTo == null || !returnTo.startsWith("/") || returnTo.startsWith("//") || returnTo.contains("\\") || returnTo.length() > 300) return "/";
    return returnTo;
  }

  static String clientIp(HttpServletRequest request) {
    String fwd = request.getHeader("X-Forwarded-For");
    return fwd != null && !fwd.isBlank() ? fwd.split(",")[0].trim() : request.getRemoteAddr();
  }

  @GetMapping("/{provider}/start")
  void start(@PathVariable String provider, @RequestParam(required = false) String returnTo, HttpServletRequest request, HttpServletResponse response)
      throws IOException {
    var p = provider(provider);
    if (!limiter.tryAcquire("start:" + clientIp(request))) throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "잠시 뒤 다시 시도해 주세요.");
    if (!settings.configured(p)) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "이 로그인 방식은 아직 준비 중이에요.");
    String state = Crypto.randomToken();
    String verifier = Crypto.randomToken() + Crypto.randomToken().substring(0, 20);
    String nonce = Crypto.randomToken();
    repository.saveState(state, p.name(), verifier, nonce, safeReturnTo(returnTo));
    response.sendRedirect(social.authorizeUrl(p, state, verifier, nonce));
  }

  @GetMapping("/{provider}/callback")
  void callback(@PathVariable String provider, @RequestParam(required = false) String code, @RequestParam(required = false) String state,
      @RequestParam(required = false) String error, HttpServletResponse response) throws IOException {
    finish(provider(provider), code, state, error, response);
  }

  /** Apple은 form_post 로 돌아온다. */
  @PostMapping(value = "/apple/callback", consumes = "application/x-www-form-urlencoded")
  void appleCallback(@RequestParam(required = false) String code, @RequestParam(required = false) String state,
      @RequestParam(required = false) String error, HttpServletResponse response) throws IOException {
    finish(Provider.APPLE, code, state, error, response);
  }

  void finish(Provider p, String code, String state, String error, HttpServletResponse response) throws IOException {
    var saved = state == null ? java.util.Optional.<AccountRepository.OAuthState>empty() : repository.consumeState(state);
    if (error != null || code == null || saved.isEmpty() || !saved.get().provider().equals(p.name())) {
      response.sendRedirect(settings.publicBaseUrl + "/login?error=" + (error != null ? "cancelled" : "state"));
      return;
    }
    try {
      var profile = social.exchange(p, code, state, saved.get().codeVerifier(), saved.get().nonce());
      var user = accounts.loginOrCreate(p, profile);
      sessions.start(user.id(), response);
      String next = saved.get().returnTo();
      response.sendRedirect(settings.publicBaseUrl + (user.agreed() ? next : "/login/welcome?next=" + URLEncoder.encode(next, StandardCharsets.UTF_8)));
    } catch (SocialLoginClient.LoginFailed e) {
      log.warn("{} 로그인 실패: {}", p, e.getMessage());
      response.sendRedirect(settings.publicBaseUrl + "/login?error=" + p.name().toLowerCase(Locale.ROOT));
    }
  }

  public record DevLoginRequest(String nickname) {}

  /** 개발·테스트 전용(DEV_LOGIN_ENABLED=true일 때만). 운영에서는 404. */
  @PostMapping("/dev-login")
  Map<String, Object> devLogin(@RequestBody(required = false) DevLoginRequest body, HttpServletRequest request, HttpServletResponse response) {
    if (!settings.configured(Provider.DEV)) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "없는 경로예요.");
    if (!limiter.tryAcquire("dev:" + clientIp(request))) throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "잠시 뒤 다시 시도해 주세요.");
    String nick = body == null || body.nickname() == null || body.nickname().isBlank() ? "테스트" : body.nickname().trim();
    var user = accounts.loginOrCreate(Provider.DEV, new SocialProfile("dev:" + nick, nick));
    sessions.start(user.id(), response);
    return Map.of("user", user);
  }

  /** 비밀번호가 로그·예외 메시지에 찍히지 않게 toString을 가린다. */
  public record LocalAuthRequest(String username, String password) {
    @Override
    public String toString() { return "LocalAuthRequest[username=***, password=***]"; }
  }

  private void limit(String key) {
    if (!limiter.tryAcquire(key)) throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "잠시 뒤 다시 시도해 주세요.");
  }

  /** 아이디·비밀번호 가입. JSON만 받는다(다른 사이트의 폼 제출로 가입·로그인시키는 CSRF 차단). */
  @PostMapping(value = "/local/signup", consumes = "application/json")
  Map<String, Object> localSignup(@RequestBody LocalAuthRequest body, HttpServletRequest request, HttpServletResponse response) {
    response.setHeader("Cache-Control", "no-store");
    limit("signup:" + clientIp(request));
    var user = local.signup(body.username(), body.password());
    sessions.rotate(request, response, user.id());
    return Map.of("user", user);
  }

  @PostMapping(value = "/local/login", consumes = "application/json")
  Map<String, Object> localLogin(@RequestBody LocalAuthRequest body, HttpServletRequest request, HttpServletResponse response) {
    response.setHeader("Cache-Control", "no-store");
    limit("local:" + clientIp(request));
    String u = body.username() == null ? "" : body.username().trim().toLowerCase(Locale.ROOT);
    if (u.length() <= 40) limit("local-user:" + u);
    var user = local.login(body.username(), body.password());
    sessions.rotate(request, response, user.id());
    return Map.of("user", user);
  }

  @PostMapping("/logout")
  Map<String, Object> logout(HttpServletRequest request, HttpServletResponse response) {
    sessions.end(request, response);
    return Map.of("ok", true);
  }
}
