package com.housinglab.api.account;

import com.housinglab.api.account.AccountModels.SocialProfile;
import com.housinglab.api.account.AccountSettings.Provider;
import java.math.BigInteger;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.Signature;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.RSAPublicKeySpec;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * 카카오·네이버·Apple 로그인(인가 코드 방식, 서버에서 교환).
 * 받는 값은 제공자 고유 식별값과 닉네임뿐이다. 이메일 등 다른 동의 항목은 요청하지 않는다.
 */
@Component
public class SocialLoginClient {
  static final JsonMapper JSON = JsonMapper.builder().build();
  private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
  private final AccountSettings settings;

  public SocialLoginClient(AccountSettings settings) {
    this.settings = settings;
  }

  public static class LoginFailed extends RuntimeException {
    public LoginFailed(String message) { super(message); }
  }

  public String authorizeUrl(Provider p, String state, String codeVerifier, String nonce) {
    var q = new LinkedHashMap<String, String>();
    q.put("response_type", "code");
    q.put("redirect_uri", settings.redirectUri(p));
    q.put("state", state);
    return switch (p) {
      case KAKAO -> {
        q.put("client_id", settings.kakaoClientId);
        q.put("code_challenge", Crypto.codeChallenge(codeVerifier));
        q.put("code_challenge_method", "S256");
        yield "https://kauth.kakao.com/oauth/authorize?" + query(q);
      }
      case NAVER -> {
        q.put("client_id", settings.naverClientId);
        yield "https://nid.naver.com/oauth2.0/authorize?" + query(q);
      }
      case APPLE -> {
        q.put("client_id", settings.appleClientId);
        q.put("response_mode", "form_post");
        q.put("nonce", Crypto.sha256(nonce));
        yield "https://appleid.apple.com/auth/authorize?" + query(q);
      }
      case DEV, LOCAL -> throw new IllegalArgumentException(p + " 로그인은 인가 화면이 없어요.");
    };
  }

  public SocialProfile exchange(Provider p, String code, String state, String codeVerifier, String nonce) {
    return switch (p) {
      case KAKAO -> {
        var token = post("https://kauth.kakao.com/oauth/token", form(Map.of(
            "grant_type", "authorization_code", "client_id", settings.kakaoClientId, "redirect_uri", settings.redirectUri(p),
            "code", code, "code_verifier", codeVerifier), settings.kakaoClientSecret.isEmpty() ? Map.of() : Map.of("client_secret", settings.kakaoClientSecret)));
        yield parseKakaoProfile(getJson("https://kapi.kakao.com/v2/user/me", accessToken(token)));
      }
      case NAVER -> {
        var token = post("https://nid.naver.com/oauth2.0/token", form(Map.of(
            "grant_type", "authorization_code", "client_id", settings.naverClientId, "client_secret", settings.naverClientSecret,
            "code", code, "state", state), Map.of()));
        yield parseNaverProfile(getJson("https://openapi.naver.com/v1/nid/me", accessToken(token)));
      }
      case APPLE -> {
        var token = post("https://appleid.apple.com/auth/token", form(Map.of(
            "grant_type", "authorization_code", "client_id", settings.appleClientId, "client_secret", appleClientSecret(Instant.now()),
            "code", code, "redirect_uri", settings.redirectUri(p)), Map.of()));
        String idToken = token.path("id_token").asString("");
        JsonNode jwks = getJson("https://appleid.apple.com/auth/keys", null);
        yield verifyAppleIdToken(idToken, jwks, settings.appleClientId, Crypto.sha256(nonce), Instant.now());
      }
      case DEV, LOCAL -> throw new IllegalArgumentException(p.name());
    };
  }

  // ---------------------------------------------------------------- 응답 해석(테스트 대상)

  static SocialProfile parseKakaoProfile(JsonNode me) {
    String id = me.path("id").asString("");
    if (id.isEmpty()) throw new LoginFailed("카카오 응답에 회원 번호가 없어요.");
    String nick = me.path("kakao_account").path("profile").path("nickname").asString("");
    if (nick.isEmpty()) nick = me.path("properties").path("nickname").asString("");
    return new SocialProfile(id, nick);
  }

  static SocialProfile parseNaverProfile(JsonNode me) {
    if (!"00".equals(me.path("resultcode").asString(""))) throw new LoginFailed("네이버 응답 오류: " + me.path("message").asString(""));
    String id = me.path("response").path("id").asString("");
    if (id.isEmpty()) throw new LoginFailed("네이버 응답에 회원 식별값이 없어요.");
    return new SocialProfile(id, me.path("response").path("nickname").asString(""));
  }

  /** Apple id_token(RS256) 서명·발급자·대상·만료·nonce 확인. Apple은 닉네임을 주지 않으므로 빈 값. */
  static SocialProfile verifyAppleIdToken(String idToken, JsonNode jwks, String clientId, String nonceHash, Instant now) {
    String[] parts = idToken.split("\\.");
    if (parts.length != 3) throw new LoginFailed("Apple 토큰 형식이 올바르지 않아요.");
    var dec = Base64.getUrlDecoder();
    JsonNode header = JSON.readTree(new String(dec.decode(parts[0]), StandardCharsets.UTF_8));
    JsonNode claims = JSON.readTree(new String(dec.decode(parts[1]), StandardCharsets.UTF_8));
    if (!"RS256".equals(header.path("alg").asString(""))) throw new LoginFailed("Apple 토큰 알고리즘이 달라요.");
    JsonNode key = null;
    for (JsonNode k : jwks.path("keys")) if (k.path("kid").asString("").equals(header.path("kid").asString(""))) key = k;
    if (key == null) throw new LoginFailed("Apple 공개키를 찾지 못했어요.");
    try {
      var spec = new RSAPublicKeySpec(new BigInteger(1, dec.decode(key.path("n").asString())), new BigInteger(1, dec.decode(key.path("e").asString())));
      var sig = Signature.getInstance("SHA256withRSA");
      sig.initVerify(KeyFactory.getInstance("RSA").generatePublic(spec));
      sig.update((parts[0] + "." + parts[1]).getBytes(StandardCharsets.US_ASCII));
      if (!sig.verify(dec.decode(parts[2]))) throw new LoginFailed("Apple 토큰 서명이 맞지 않아요.");
    } catch (LoginFailed e) {
      throw e;
    } catch (Exception e) {
      throw new LoginFailed("Apple 토큰 서명을 확인하지 못했어요.");
    }
    if (!"https://appleid.apple.com".equals(claims.path("iss").asString(""))) throw new LoginFailed("Apple 토큰 발급자가 달라요.");
    if (!clientId.equals(claims.path("aud").asString(""))) throw new LoginFailed("Apple 토큰 대상이 달라요.");
    if (claims.path("exp").asLong(0) < now.getEpochSecond()) throw new LoginFailed("Apple 토큰이 만료됐어요.");
    if (!nonceHash.equals(claims.path("nonce").asString(""))) throw new LoginFailed("Apple 토큰 nonce가 달라요.");
    String sub = claims.path("sub").asString("");
    if (sub.isEmpty()) throw new LoginFailed("Apple 토큰에 식별값이 없어요.");
    return new SocialProfile(sub, "");
  }

  /** Apple client_secret: ES256 JWT(유효 5분). */
  String appleClientSecret(Instant now) {
    try {
      var enc = Base64.getUrlEncoder().withoutPadding();
      String header = enc.encodeToString(("{\"alg\":\"ES256\",\"kid\":\"" + settings.appleKeyId + "\"}").getBytes(StandardCharsets.UTF_8));
      String body = enc.encodeToString(JSON.writeValueAsString(Map.of("iss", settings.appleTeamId, "iat", now.getEpochSecond(),
          "exp", now.getEpochSecond() + 300, "aud", "https://appleid.apple.com", "sub", settings.appleClientId)).getBytes(StandardCharsets.UTF_8));
      String pem = settings.applePrivateKey.replaceAll("-----[A-Z ]+-----", "").replaceAll("\\s", "");
      var key = KeyFactory.getInstance("EC").generatePrivate(new PKCS8EncodedKeySpec(Base64.getDecoder().decode(pem)));
      var sig = Signature.getInstance("SHA256withECDSAinP1363Format");
      sig.initSign(key);
      sig.update((header + "." + body).getBytes(StandardCharsets.US_ASCII));
      return header + "." + body + "." + enc.encodeToString(sig.sign());
    } catch (Exception e) {
      throw new LoginFailed("Apple 로그인 키 설정을 확인해 주세요.");
    }
  }

  // ---------------------------------------------------------------- HTTP

  static String accessToken(JsonNode token) {
    String t = token.path("access_token").asString("");
    if (t.isEmpty()) throw new LoginFailed("로그인 토큰을 받지 못했어요: " + token.path("error").asString("unknown"));
    return t;
  }

  static String form(Map<String, String> a, Map<String, String> b) {
    var all = new LinkedHashMap<String, String>(a);
    all.putAll(b);
    return query(all);
  }

  static String query(Map<String, String> q) {
    return q.entrySet().stream().map(e -> URLEncoder.encode(e.getKey(), StandardCharsets.UTF_8) + "=" + URLEncoder.encode(e.getValue(), StandardCharsets.UTF_8))
        .collect(Collectors.joining("&"));
  }

  JsonNode post(String url, String body) {
    var req = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(10))
        .header("Content-Type", "application/x-www-form-urlencoded;charset=utf-8").POST(HttpRequest.BodyPublishers.ofString(body)).build();
    return send(req);
  }

  JsonNode getJson(String url, String bearer) {
    var b = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(10)).GET();
    if (bearer != null) b.header("Authorization", "Bearer " + bearer);
    return send(b.build());
  }

  private JsonNode send(HttpRequest req) {
    for (int attempt = 1; ; attempt++) {
      try {
        var res = http.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if (res.statusCode() >= 500 && attempt < 2) continue;
        return JSON.readTree(res.body());
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        throw new LoginFailed("로그인이 중단됐어요.");
      } catch (Exception e) {
        if (attempt >= 2) throw new LoginFailed("로그인 서버에 연결하지 못했어요.");
      }
    }
  }
}
