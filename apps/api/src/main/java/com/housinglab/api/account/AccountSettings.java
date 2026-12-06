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
  /** 비밀번호 pepper(서버에만). 비어 있으면 아이디·비밀번호 로그인을 끈다. 한 번 정하면 바꾸지 말 것(바꿀 땐 PREVIOUS로 옮김). */
  final String passwordPepper;
  final String passwordPepperPrevious;
  /** 포트원 V2 본인인증(PASS 등). storeId·channelKey는 브라우저에 줘도 되는 값, apiSecret은 서버에만. */
  final String portoneStoreId;
  final String portoneIdentityChannelKey;
  final String portoneApiSecret;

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
      @Value("${housing-lab.account.session-days:30}") int sessionDays,
      @Value("${PASSWORD_PEPPER:}") String passwordPepper,
      @Value("${PASSWORD_PEPPER_PREVIOUS:}") String passwordPepperPrevious,
      @Value("${PORTONE_STORE_ID:}") String portoneStoreId,
      @Value("${PORTONE_IDENTITY_CHANNEL_KEY:}") String portoneIdentityChannelKey,
      @Value("${PORTONE_API_SECRET:}") String portoneApiSecret) {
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
    this.passwordPepper = passwordPepper.trim();
    this.passwordPepperPrevious = passwordPepperPrevious.trim();
    this.portoneStoreId = portoneStoreId.trim();
    this.portoneIdentityChannelKey = portoneIdentityChannelKey.trim();
    this.portoneApiSecret = portoneApiSecret.trim();
  }

  /** 세 값이 모두 있어야 본인인증을 켠다. 꺼져 있으면 가입 때 본인인증을 요구하지 않는다(개발·키 받기 전). */
  public boolean identityEnabled() {
    return !portoneStoreId.isEmpty() && !portoneIdentityChannelKey.isEmpty() && !portoneApiSecret.isEmpty();
  }

  public boolean secureCookie() { return publicBaseUrl.startsWith("https://"); }

  public boolean configured(Provider p) {
    return switch (p) {
      case KAKAO -> !kakaoClientId.isEmpty();
      case NAVER -> !naverClientId.isEmpty() && !naverClientSecret.isEmpty();
      case APPLE -> !appleClientId.isEmpty() && !appleTeamId.isEmpty() && !appleKeyId.isEmpty() && !applePrivateKey.isEmpty();
      case DEV -> devLoginEnabled;
      case LOCAL -> passwordPepper.length() >= 32;
    };
  }

  public String redirectUri(Provider p) {
    return publicBaseUrl + "/api/v1/auth/" + p.name().toLowerCase() + "/callback";
  }

  public enum Provider { KAKAO, NAVER, APPLE, DEV, LOCAL }
}
