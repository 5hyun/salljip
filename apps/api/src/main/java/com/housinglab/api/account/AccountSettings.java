package com.housinglab.api.account;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** 로그인 관련 설정. 키가 없는 제공자는 화면에서 숨기고 시작 요청은 503. */
@Component
public class AccountSettings {
  public static final String TERMS_VERSION = "2026-12-draft";
  public static final String PRIVACY_VERSION = "2026-12-draft";

  final String publicBaseUrl;
  final String sessionSecret;
  final boolean devLoginEnabled;
  final String kakaoClientId;
  final String kakaoClientSecret;
  final String naverClientId;
  final String naverClientSecret;
  final String appleClientId;
  final String appleTeamId;
  final String appleKeyId;
  final String applePrivateKey;
  final int sessionDays;

  public AccountSettings(
      @Value("${housing-lab.account.public-base-url:${PUBLIC_BASE_URL:http://localhost:3000}}") String publicBaseUrl,
      @Value("${housing-lab.account.session-secret:${SESSION_SECRET:}}") String sessionSecret,
      @Value("${housing-lab.account.dev-login:${DEV_LOGIN_ENABLED:false}}") boolean devLoginEnabled,
      @Value("${KAKAO_CLIENT_ID:}") String kakaoClientId,
      @Value("${KAKAO_CLIENT_SECRET:}") String kakaoClientSecret,
      @Value("${NAVER_LOGIN_CLIENT_ID:}") String naverClientId,
      @Value("${NAVER_LOGIN_CLIENT_SECRET:}") String naverClientSecret,
      @Value("${APPLE_CLIENT_ID:}") String appleClientId,
      @Value("${APPLE_TEAM_ID:}") String appleTeamId,
      @Value("${APPLE_KEY_ID:}") String appleKeyId,
      @Value("${APPLE_PRIVATE_KEY:}") String applePrivateKey,
      @Value("${housing-lab.account.session-days:30}") int sessionDays) {
    this.publicBaseUrl = publicBaseUrl.replaceAll("/+$", "");
    // 비밀값이 없으면 개발용 임시값(프로세스마다 다름 → 재시작하면 세션·해시가 바뀜). 운영은 반드시 SESSION_SECRET.
    this.sessionSecret = sessionSecret.isBlank() ? Crypto.randomToken() : sessionSecret;
    this.devLoginEnabled = devLoginEnabled;
    this.kakaoClientId = kakaoClientId.trim();
    this.kakaoClientSecret = kakaoClientSecret.trim();
    this.naverClientId = naverClientId.trim();
    this.naverClientSecret = naverClientSecret.trim();
    this.appleClientId = appleClientId.trim();
    this.appleTeamId = appleTeamId.trim();
    this.appleKeyId = appleKeyId.trim();
    this.applePrivateKey = applePrivateKey.replace("\\n", "\n").trim();
    this.sessionDays = sessionDays;
  }

  public boolean secureCookie() { return publicBaseUrl.startsWith("https://"); }

  public boolean configured(Provider p) {
    return switch (p) {
      case KAKAO -> !kakaoClientId.isEmpty();
      case NAVER -> !naverClientId.isEmpty() && !naverClientSecret.isEmpty();
      case APPLE -> !appleClientId.isEmpty() && !appleTeamId.isEmpty() && !appleKeyId.isEmpty() && !applePrivateKey.isEmpty();
      case DEV -> devLoginEnabled;
    };
  }

  public String redirectUri(Provider p) {
    return publicBaseUrl + "/api/v1/auth/" + p.name().toLowerCase() + "/callback";
  }

  public enum Provider { KAKAO, NAVER, APPLE, DEV }
}
