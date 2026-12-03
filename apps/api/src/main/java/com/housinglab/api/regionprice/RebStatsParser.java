package com.housinglab.api.regionprice;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** R-ONE SttsApiTblData 응답 파서. */
public final class RebStatsParser {
  private static final JsonMapper JSON = JsonMapper.builder().build();

  private RebStatsParser() {}

  public record Row(String month, String clsId, BigDecimal value, String unit) {}

  public static class RebApiException extends RuntimeException {
    private final String code;
    public RebApiException(String code, String message) {
      super(message);
      this.code = code;
    }
    public String code() { return code; }
  }

  public static List<Row> parse(String body) {
    JsonNode root = JSON.readTree(body);
    JsonNode data = root.path("SttsApiTblData");
    if (data.isMissingNode()) {
      // 오류 응답은 {"RESULT":{"CODE":"ERROR-290",...}} 형태로 온다.
      JsonNode result = root.path("RESULT");
      String code = result.path("CODE").asString("UNKNOWN");
      if (code.equals("INFO-200")) return List.of();
      throw new RebApiException(code, result.path("MESSAGE").asString("R-ONE 응답 형식이 예상과 다릅니다."));
    }
    String code = data.path(0).path("head").path(1).path("RESULT").path("CODE").asString("");
    if (code.equals("INFO-200")) return List.of();
    if (!code.equals("INFO-000")) throw new RebApiException(code, "R-ONE 오류 " + code);
    var rows = new ArrayList<Row>();
    for (JsonNode row : data.path(1).path("row")) {
      JsonNode value = row.path("DTA_VAL");
      if (value.isNull() || value.isMissingNode()) continue;
      rows.add(new Row(row.path("WRTTIME_IDTFR_ID").asString(), row.path("CLS_ID").asString(), new BigDecimal(value.asString()), row.path("UI_NM").asString("")));
    }
    return rows;
  }

  /** 천원 단위 값을 원으로 바꾸고 만원 단위로 맞춘다(평균값의 원 단위 끝자리는 의미가 없다). */
  public static long toWon(BigDecimal value, String unit) {
    if (!unit.equals("천원")) throw new RebApiException("UNIT", "예상하지 못한 단위: " + unit);
    return value.multiply(BigDecimal.valueOf(1000)).divide(BigDecimal.valueOf(10_000), 0, RoundingMode.HALF_UP).longValueExact() * 10_000;
  }
}
