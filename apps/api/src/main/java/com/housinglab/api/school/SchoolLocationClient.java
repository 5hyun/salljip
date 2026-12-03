package com.housinglab.api.school;

import com.housinglab.api.ingestion.MolitApiException;
import com.housinglab.api.ingestion.MolitResponseParser;
import com.housinglab.api.usage.ApiProvider;
import com.housinglab.api.usage.ApiUsageRecorder;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * 공공데이터포털 "전국초중등학교위치표준데이터" 오픈API 호출.
 * 응답은 data.go.kr 공통 XML 형식이라 실거래가와 같은 파서를 쓴다.
 * 서비스키는 URL에만 넣고, 예외·로그 메시지에는 남기지 않는다.
 */
@Component
public class SchoolLocationClient {
  static final int PAGE_SIZE = 1000;

  private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
  private final String baseUrl;
  private final String serviceKey;
  private final ApiUsageRecorder usage;

  public SchoolLocationClient(
      @Value("${housing-lab.schools.base-url:https://api.data.go.kr/openapi/tn_pubr_public_elesch_mskul_lc_api}") String baseUrl,
      @Value("${housing-lab.data-go-kr.api-key:}") String serviceKey,
      ApiUsageRecorder usage) {
    this.baseUrl = baseUrl;
    this.serviceKey = serviceKey;
    this.usage = usage;
  }

  public boolean configured() { return !serviceKey.isBlank(); }

  /** @param filters 표준 요청변수(예: cddcNm=서울특별시교육청). 비어 있으면 전국. */
  public MolitResponseParser.Page fetch(int page, Map<String, String> filters) {
    var query = new StringBuilder("?serviceKey=").append(URLEncoder.encode(serviceKey, StandardCharsets.UTF_8))
        .append("&type=xml&pageNo=").append(page).append("&numOfRows=").append(PAGE_SIZE);
    filters.forEach((key, value) -> query.append('&').append(key).append('=').append(URLEncoder.encode(value, StandardCharsets.UTF_8)));
    var request = HttpRequest.newBuilder(URI.create(baseUrl + query)).timeout(Duration.ofSeconds(60)).GET().build();
    for (int attempt = 1; ; attempt++) {
      try {
        var response = http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if (response.statusCode() != 200) usage.failure(ApiProvider.SCHOOL_LOCATION);
        if (response.statusCode() >= 500 && attempt < 3) { pause(attempt); continue; }
        if (response.statusCode() != 200) throw new MolitApiException("HTTP" + response.statusCode(), "학교위치 표준데이터 호출 실패");
        MolitResponseParser.Page result;
        try {
          result = MolitResponseParser.parse(response.body());
        } catch (MolitApiException e) {
          usage.failure(ApiProvider.SCHOOL_LOCATION); // 미등록 키·트래픽 초과도 HTTP 200으로 온다.
          throw new MolitApiException(e.code(), "학교위치 표준데이터 오류: " + redact(e.getMessage()));
        }
        usage.success(ApiProvider.SCHOOL_LOCATION);
        return result;
      } catch (IOException e) {
        usage.failure(ApiProvider.SCHOOL_LOCATION);
        if (attempt >= 3) throw new MolitApiException("IO", "학교위치 표준데이터 호출 실패: " + redact(e.getMessage()));
        pause(attempt);
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        throw new MolitApiException("INTERRUPTED", "수집이 중단되었습니다.");
      }
    }
  }

  /** 혹시라도 메시지에 키가 섞여 나오면 지운다. */
  private String redact(String message) {
    if (message == null || serviceKey.isBlank()) return message;
    return message.replace(serviceKey, "***").replace(URLEncoder.encode(serviceKey, StandardCharsets.UTF_8), "***");
  }

  private static void pause(int attempt) {
    try {
      Thread.sleep(1000L * attempt);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }
}
