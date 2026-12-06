package com.housinglab.api.account;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/** 휴대폰 본인인증(PASS 등)과, 그걸로 하는 비밀번호 재설정. 모두 JSON만 받는다. */
@RestController
@RequestMapping("/api/v1/auth")
public class IdentityController {
  private final AccountSettings settings;
  private final IdentityService identity;
  private final LocalAuthService local;
  private final SessionService sessions;
  private final RateLimiter limiter;

  public IdentityController(AccountSettings settings, IdentityService identity, LocalAuthService local, SessionService sessions, RateLimiter limiter) {
    this.settings = settings;
    this.identity = identity;
    this.local = local;
    this.sessions = sessions;
    this.limiter = limiter;
  }

  private void limit(String key) {
    if (!limiter.tryAcquire(key)) throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "잠시 뒤 다시 시도해 주세요.");
  }

  /** 브라우저가 인증창을 열 때 쓰는 공개값. API 비밀키는 절대 내보내지 않는다. */
  @GetMapping("/identity/config")
  Map<String, Object> config() {
    var m = new LinkedHashMap<String, Object>();
    m.put("enabled", identity.enabled());
    if (identity.enabled()) {
      m.put("storeId", settings.portoneStoreId);
      m.put("channelKey", settings.portoneIdentityChannelKey);
    }
    return m;
  }

  public record StartRequest(String purpose) {}

  public record CompleteRequest(String identityVerificationId) {}

  public record ResetRequest(String identityVerificationId, String username, String password) {
    @Override
    public String toString() { return "ResetRequest[***]"; }
  }

  @PostMapping(value = "/identity/start", consumes = "application/json")
  Map<String, Object> start(@RequestBody StartRequest body, HttpServletRequest request, HttpServletResponse response) {
    response.setHeader("Cache-Control", "no-store");
    limit("idv:" + AuthController.clientIp(request));
    boolean reset = body != null && "reset".equalsIgnoreCase(body.purpose());
    String id = reset ? identity.start(IdentityService.Purpose.RESET, null)
        : identity.start(IdentityService.Purpose.SIGNUP, sessions.require(request).id());
    return Map.of("identityVerificationId", id);
  }

  @PostMapping(value = "/identity/complete", consumes = "application/json")
  Map<String, Object> complete(@RequestBody CompleteRequest body, HttpServletRequest request, HttpServletResponse response) {
    response.setHeader("Cache-Control", "no-store");
    limit("idv:" + AuthController.clientIp(request));
    var user = sessions.require(request);
    identity.completeSignup(user.id(), body.identityVerificationId());
    return Map.of("verified", true);
  }

  /** 비밀번호 찾기: 본인인증 → 아이디 + 새 비밀번호. 성공하면 모든 기기 로그아웃, 다시 로그인하게 한다. */
  @PostMapping(value = "/local/reset", consumes = "application/json")
  Map<String, Object> reset(@RequestBody ResetRequest body, HttpServletRequest request, HttpServletResponse response) {
    response.setHeader("Cache-Control", "no-store");
    limit("reset:" + AuthController.clientIp(request));
    // 인증 번호는 한 번만 쓸 수 있으니, 입력 형식부터 확인하고 소비한다.
    LocalAuthService.checkPassword(LocalAuthService.normalizeUsername(body.username()), body.password());
    var userId = identity.userForReset(body.identityVerificationId());
    local.resetPassword(userId, body.username(), body.password());
    sessions.end(request, response);
    return Map.of("ok", true);
  }
}
