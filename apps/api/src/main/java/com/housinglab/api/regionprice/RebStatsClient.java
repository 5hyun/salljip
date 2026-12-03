package com.housinglab.api.regionprice;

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
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** 한국부동산원 R-ONE 부동산통계 Open API. 인증키는 REB_API_KEY. */
@Component
public class RebStatsClient {
  static final String BASE = "https://www.reb.or.kr/r-one/openapi/SttsApiTblData.do";
  private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
  private final String key;
  private final ApiUsageRecorder usage;

  public RebStatsClient(@Value("${housing-lab.reb.api-key:}") String key, ApiUsageRecorder usage) {
    this.key = key.trim();
    this.usage = usage;
  }

  public boolean configured() { return !key.isEmpty(); }

  /** 한 지역·한 통계표의 월별 값(start~end, YYYYMM). */
  public List<RebStatsParser.Row> monthly(String statblId, String clsId, String start, String end) {
    String url = BASE + "?KEY=" + URLEncoder.encode(key, StandardCharsets.UTF_8) + "&Type=json&pIndex=1&pSize=100"
        + "&STATBL_ID=" + statblId + "&DTACYCLE_CD=MM&CLS_ID=" + clsId + "&START_WRTTIME=" + start + "&END_WRTTIME=" + end;
    var request = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(20)).GET().build();
    try {
      var response = http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
      if (response.statusCode() != 200) {
        usage.failure(ApiProvider.REB_RONE);
        throw new RebStatsParser.RebApiException("HTTP" + response.statusCode(), "R-ONE 호출 실패");
      }
      var rows = RebStatsParser.parse(response.body());
      usage.success(ApiProvider.REB_RONE);
      return rows;
    } catch (RebStatsParser.RebApiException e) {
      usage.failure(ApiProvider.REB_RONE);
      throw new RebStatsParser.RebApiException(e.code(), redact(e.getMessage()));
    } catch (IOException e) {
      usage.failure(ApiProvider.REB_RONE);
      throw new RebStatsParser.RebApiException("IO", "R-ONE 호출 실패: " + redact(e.getMessage()));
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new RebStatsParser.RebApiException("INTERRUPTED", "수집이 중단되었습니다.");
    }
  }

  private String redact(String message) {
    if (message == null || key.isEmpty()) return message;
    return message.replace(key, "***");
  }
}
