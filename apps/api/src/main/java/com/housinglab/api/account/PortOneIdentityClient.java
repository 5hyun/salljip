package com.housinglab.api.account;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * 포트원 V2 본인인증 단건 조회(GET /identity-verifications/{id}).
 * 브라우저가 보낸 "성공"은 믿지 않고, 서버가 API 비밀키로 포트원에 직접 물어본 결과만 쓴다.
 * 응답의 이름·전화번호·성별은 읽지도 넘기지도 않는다(CI·생년월일만).
 */
@Component
public class PortOneIdentityClient {
  static final JsonMapper JSON = JsonMapper.builder().build();
  private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
  private final AccountSettings settings;

  public PortOneIdentityClient(AccountSettings settings) {
    this.settings = settings;
  }

  /** 인증된 사람의 CI와 생년월일. 다른 개인정보는 담지 않는다. */
  public record Verified(String ci, LocalDate birthDate) {
    @Override
    public String toString() { return "Verified[***]"; }
  }

  public static class Failed extends RuntimeException {
    public Failed(String message) { super(message); }
  }

  public Verified fetch(String identityVerificationId) {
    String url = "https://api.portone.io/identity-verifications/" + URLEncoder.encode(identityVerificationId, StandardCharsets.UTF_8)
        + "?storeId=" + URLEncoder.encode(settings.portoneStoreId, StandardCharsets.UTF_8);
    try {
      var response = http.send(HttpRequest.newBuilder(URI.create(url))
          .header("Authorization", "PortOne " + settings.portoneApiSecret)
          .timeout(Duration.ofSeconds(10)).GET().build(), HttpResponse.BodyHandlers.ofString());
      if (response.statusCode() == 404) throw new Failed("본인인증 내역을 찾지 못했어요.");
      if (response.statusCode() / 100 != 2) throw new Failed("본인인증 확인 서버 응답 오류(" + response.statusCode() + ")");
      return parse(JSON.readTree(response.body()), identityVerificationId, settings.portoneStoreId);
    } catch (Failed e) {
      throw e;
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new Failed("본인인증 확인이 중단됐어요.");
    } catch (Exception e) {
      throw new Failed("본인인증 결과를 확인하지 못했어요.");
    }
  }

  /** 상태가 VERIFIED이고, 요청한 번호·우리 상점의 건이며, CI·생년월일이 있어야 통과. */
  static Verified parse(JsonNode body, String expectedId, String expectedStoreId) {
    if (!"VERIFIED".equals(body.path("status").asString(""))) throw new Failed("본인인증이 끝나지 않았어요.");
    if (!expectedId.equals(body.path("id").asString(""))) throw new Failed("본인인증 번호가 맞지 않아요.");
    String store = body.path("storeId").asString("");
    if (!store.isEmpty() && !store.equals(expectedStoreId)) throw new Failed("다른 상점의 본인인증이에요.");
    JsonNode c = body.path("verifiedCustomer");
    String ci = c.path("ci").asString("");
    if (ci.isEmpty()) throw new Failed("본인인증 결과에 식별값(CI)이 없어요.");
    try {
      return new Verified(ci, LocalDate.parse(c.path("birthDate").asString("")));
    } catch (DateTimeParseException e) {
      throw new Failed("본인인증 결과에 생년월일이 없어요.");
    }
  }
}
