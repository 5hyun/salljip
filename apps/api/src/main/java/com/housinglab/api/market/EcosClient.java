package com.housinglab.api.market;

import com.housinglab.api.usage.ApiUsageRecorder;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** 한국은행 ECOS Open API. 키: ECOS_API_KEY. 타임아웃 15초, 5xx·IO 오류는 3번까지 재시도. */
@Component
public class EcosClient {
  static final String BASE = "https://ecos.bok.or.kr/api/StatisticSearch";
  private static final JsonMapper JSON = JsonMapper.builder().build();
  private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
  private final String key;
  private final ApiUsageRecorder usage;

  public EcosClient(@Value("${housing-lab.ecos.api-key:}") String key, ApiUsageRecorder usage) {
    this.key = key.trim();
    this.usage = usage;
  }

  public boolean configured() { return !key.isEmpty(); }

  /** @return 기간(YYYY-MM) → 값. start/end 는 YYYYMM */
  public Map<String, Double> monthly(MarketSeries s, String start, String end) {
    String path = "/" + URLEncoder.encode(key, StandardCharsets.UTF_8) + "/json/kr/1/1000/" + s.statCode + "/M/" + start + "/" + end + "/" + s.itemCode
        + (s.itemCode2 == null ? "" : "/" + s.itemCode2);
    var request = HttpRequest.newBuilder(URI.create(BASE + path)).timeout(Duration.ofSeconds(15)).GET().build();
    for (int attempt = 1; ; attempt++) {
      try {
        var response = http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if (response.statusCode() >= 500 && attempt < 3) { sleep(attempt); continue; }
        if (response.statusCode() != 200) {
          usage.failure(com.housinglab.api.usage.ApiProvider.ECOS);
          throw new IllegalStateException("ECOS HTTP " + response.statusCode());
        }
        var result = parse(response.body());
        usage.success(com.housinglab.api.usage.ApiProvider.ECOS);
        return result;
      } catch (IOException e) {
        usage.failure(com.housinglab.api.usage.ApiProvider.ECOS);
        if (attempt >= 3) throw new IllegalStateException("ECOS 호출 실패: " + e.getClass().getSimpleName());
        sleep(attempt);
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        throw new IllegalStateException("중단됨");
      }
    }
  }

  /** ECOS 응답 → 기간별 값. 오류 응답({"RESULT":{"CODE":"INFO-200"}})은 빈 결과(INFO-200) 또는 예외. */
  static Map<String, Double> parse(String body) {
    JsonNode root = JSON.readTree(body);
    JsonNode result = root.path("RESULT");
    if (!result.isMissingNode()) {
      String code = result.path("CODE").asString("");
      if (code.equals("INFO-200")) return Map.of();
      throw new IllegalStateException("ECOS 오류 " + code);
    }
    var out = new LinkedHashMap<String, Double>();
    var rows = new ArrayList<JsonNode>();
    root.path("StatisticSearch").path("row").forEach(rows::add);
    for (JsonNode row : rows) {
      String time = row.path("TIME").asString("");
      String value = row.path("DATA_VALUE").asString("").replace(",", "").trim();
      if (time.length() != 6 || value.isEmpty()) continue;
      out.putIfAbsent(time.substring(0, 4) + "-" + time.substring(4), Double.parseDouble(value));
    }
    return out;
  }

  private static void sleep(int attempt) {
    try { Thread.sleep(800L * attempt); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
  }
}
