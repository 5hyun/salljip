package com.housinglab.api.account;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.security.KeyPairGenerator;
import java.security.Signature;
import java.security.interfaces.RSAPublicKey;
import java.time.Instant;
import java.util.Base64;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class SocialLoginClientTest {
  static final JsonMapper JSON = JsonMapper.builder().build();

  @Test
  void kakaoProfileUsesIdAndNickname() {
    // 카카오 /v2/user/me 응답 예(문서 형식)
    var me = JSON.readTree("""
        {"id":123456789,"connected_at":"2026-12-04T01:00:00Z","properties":{"nickname":"옛닉"},
         "kakao_account":{"profile_nickname_needs_agreement":false,"profile":{"nickname":"우리집"}}}""");
    var p = SocialLoginClient.parseKakaoProfile(me);
    assertThat(p.subject()).isEqualTo("123456789");
    assertThat(p.nickname()).isEqualTo("우리집");
    assertThat(SocialLoginClient.parseKakaoProfile(JSON.readTree("{\"id\":7,\"properties\":{\"nickname\":\"닉\"}}")).nickname()).isEqualTo("닉");
    assertThatThrownBy(() -> SocialLoginClient.parseKakaoProfile(JSON.readTree("{}"))).isInstanceOf(SocialLoginClient.LoginFailed.class);
  }

  @Test
  void naverProfileRequiresSuccessCode() {
    var me = JSON.readTree("{\"resultcode\":\"00\",\"message\":\"success\",\"response\":{\"id\":\"abcDEF\",\"nickname\":\"이웃\"}}");
    assertThat(SocialLoginClient.parseNaverProfile(me).subject()).isEqualTo("abcDEF");
    assertThatThrownBy(() -> SocialLoginClient.parseNaverProfile(JSON.readTree("{\"resultcode\":\"024\",\"message\":\"Authentication failed\"}")))
        .isInstanceOf(SocialLoginClient.LoginFailed.class);
  }

  @Test
  void appleIdTokenSignatureAndClaimsAreChecked() throws Exception {
    var kpg = KeyPairGenerator.getInstance("RSA");
    kpg.initialize(2048);
    var kp = kpg.generateKeyPair();
    var pub = (RSAPublicKey) kp.getPublic();
    var enc = Base64.getUrlEncoder().withoutPadding();
    var jwks = JSON.readTree("{\"keys\":[{\"kty\":\"RSA\",\"kid\":\"K1\",\"alg\":\"RS256\",\"n\":\"" + enc.encodeToString(unsigned(pub.getModulus().toByteArray()))
        + "\",\"e\":\"" + enc.encodeToString(unsigned(pub.getPublicExponent().toByteArray())) + "\"}]}");
    long exp = Instant.parse("2026-12-04T01:10:00Z").getEpochSecond();
    String token = sign(kp.getPrivate(), "{\"alg\":\"RS256\",\"kid\":\"K1\"}",
        "{\"iss\":\"https://appleid.apple.com\",\"aud\":\"kr.mompyeon.web\",\"sub\":\"000123.abc\",\"exp\":" + exp + ",\"nonce\":\"NH\"}");
    var now = Instant.parse("2026-12-04T01:00:00Z");
    assertThat(SocialLoginClient.verifyAppleIdToken(token, jwks, "kr.mompyeon.web", "NH", now).subject()).isEqualTo("000123.abc");
    assertThatThrownBy(() -> SocialLoginClient.verifyAppleIdToken(token, jwks, "other", "NH", now)).hasMessageContaining("대상");
    assertThatThrownBy(() -> SocialLoginClient.verifyAppleIdToken(token, jwks, "kr.mompyeon.web", "X", now)).hasMessageContaining("nonce");
    assertThatThrownBy(() -> SocialLoginClient.verifyAppleIdToken(token, jwks, "kr.mompyeon.web", "NH", now.plusSeconds(3600))).hasMessageContaining("만료");
    String tampered = token.substring(0, token.lastIndexOf('.') + 1) + enc.encodeToString(new byte[256]);
    assertThatThrownBy(() -> SocialLoginClient.verifyAppleIdToken(tampered, jwks, "kr.mompyeon.web", "NH", now)).hasMessageContaining("서명");
  }

  static byte[] unsigned(byte[] b) {
    return b.length > 1 && b[0] == 0 ? java.util.Arrays.copyOfRange(b, 1, b.length) : b;
  }

  static String sign(java.security.PrivateKey key, String header, String claims) throws Exception {
    var enc = Base64.getUrlEncoder().withoutPadding();
    String input = enc.encodeToString(header.getBytes(StandardCharsets.UTF_8)) + "." + enc.encodeToString(claims.getBytes(StandardCharsets.UTF_8));
    var sig = Signature.getInstance("SHA256withRSA");
    sig.initSign(key);
    sig.update(input.getBytes(StandardCharsets.US_ASCII));
    return input + "." + enc.encodeToString(sig.sign());
  }

  @Test
  void authorizeUrlsCarryStateAndPkce() {
    var s = new AccountSettings("https://mompyeon.example", "secret", false, "kakao-id", "", "naver-id", "naver-secret", "", "", "", "", 30, "", "", "", "", "");
    var client = new SocialLoginClient(s);
    String kakao = client.authorizeUrl(AccountSettings.Provider.KAKAO, "ST", "verifier-verifier-verifier-verifier-verifier", "N");
    assertThat(kakao).startsWith("https://kauth.kakao.com/oauth/authorize?").contains("state=ST").contains("code_challenge_method=S256")
        .contains("redirect_uri=https%3A%2F%2Fmompyeon.example%2Fapi%2Fv1%2Fauth%2Fkakao%2Fcallback").doesNotContain("scope=");
    assertThat(client.authorizeUrl(AccountSettings.Provider.NAVER, "ST", "v", "N")).contains("client_id=naver-id").contains("state=ST");
    assertThat(s.configured(AccountSettings.Provider.APPLE)).isFalse();
    assertThat(s.configured(AccountSettings.Provider.DEV)).isFalse();
    assertThat(s.secureCookie()).isTrue();
    // PKCE S256 RFC 7636 부록 B 예시
    assertThat(Crypto.codeChallenge("dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk")).isEqualTo("E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM");
  }
}
