package com.housinglab.api.loan;

import com.housinglab.api.market.MarketSeries;
import com.housinglab.api.market.MarketSeriesRepository;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * 금리 자동 입력. 정책대출은 "사람이 승인한" 공시 기본금리만, 시중은행은 한국은행 평균 금리만 쓴다.
 * 값이 없으면 null 을 돌려주고 화면은 직접 입력을 받는다. 승인·추천 판단은 하지 않는다.
 */
@Service
public class RateSuggestionService {
  static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");
  static final int STALE_DAYS = 45;
  private static final JsonMapper JSON = JsonMapper.builder().build();
  private final JdbcTemplate jdbc;
  private final MarketSeriesRepository series;

  public RateSuggestionService(JdbcTemplate jdbc, MarketSeriesRepository series) {
    this.jdbc = jdbc;
    this.series = series;
  }

  public record Suggestion(Double ratePercent, String kind, String label, String source, String sourceUrl, LocalDate disclosedOn,
      boolean stale, String message) {}

  public Suggestion suggest(String product, Long incomeKrw, int maturity) {
    var today = LocalDate.now(SEOUL);
    if ("BANK".equals(product)) {
      String latest = series.latestPeriod(MarketSeries.MORTGAGE_RATE);
      if (latest == null) return new Suggestion(null, "NONE", null, null, null, null, false, "은행 평균 금리 자료를 아직 받지 못했어요. 직접 넣어 주세요.");
      double value = series.range(MarketSeries.MORTGAGE_RATE, latest, latest).get(latest);
      var month = YearMonth.parse(latest);
      // 한국은행은 다음 달 말에 발표하므로 기준월 말일 + 1개월을 공시일로 본다.
      var disclosed = month.plusMonths(1).atEndOfMonth();
      return new Suggestion(value, "BANK_AVERAGE", "은행 평균 금리 · " + month.getYear() + "년 " + month.getMonthValue() + "월 신규 대출 기준",
          "한국은행 경제통계시스템(ECOS)", MarketSeries.MORTGAGE_RATE.sourceUrl(), disclosed,
          ChronoUnit.DAYS.between(disclosed, today) > STALE_DAYS + 31, "평균값이에요. 실제 금리는 심사 결과에 따라 달라요.");
    }
    if (!"DIDIMDOL".equals(product) && !"BOGEUMJARI".equals(product) && !"NEWBORN_DIDIMDOL".equals(product)) {
      throw new IllegalArgumentException("product는 DIDIMDOL, BOGEUMJARI, NEWBORN_DIDIMDOL, BANK 중 하나예요.");
    }
    var rows = jdbc.query("""
        SELECT value_num, conditions::text, effective_from, source_url, source_published_at FROM loan_rules
         WHERE status = 'approved' AND product = ? AND item = 'RATE_BASE'
           AND effective_from <= ? AND (effective_to IS NULL OR effective_to >= ?)
         ORDER BY effective_from DESC""",
        (rs, i) -> new Object[] {rs.getBigDecimal(1), rs.getString(2), rs.getObject(3, LocalDate.class), rs.getString(4),
            rs.getObject(5, LocalDate.class)}, product, today, today);
    for (var row : rows) {
      Map<String, String> c = JSON.readValue((String) row[1], new TypeReference<Map<String, String>>() {});
      if (c.containsKey("maturity") && Integer.parseInt(c.get("maturity")) != maturity) continue;
      if (!incomeFits(c, incomeKrw)) continue;
      if (c.keySet().stream().anyMatch(k -> !k.equals("maturity") && !k.equals("income_max") && !k.equals("income_min_excl"))) continue;
      LocalDate disclosed = row[4] != null ? (LocalDate) row[4] : (LocalDate) row[2];
      String name = switch (product) { case "DIDIMDOL" -> "디딤돌"; case "BOGEUMJARI" -> "보금자리론"; default -> "신생아 특례"; };
      return new Suggestion(((BigDecimal) row[0]).doubleValue(), "APPROVED_RULE",
          name + " " + disclosed.getYear() + "년 " + disclosed.getMonthValue() + "월 공시 · " + maturity + "년 기본금리",
          sourceName(product), (String) row[3], disclosed,
          ChronoUnit.DAYS.between(disclosed, today) > STALE_DAYS, "우대금리를 받으면 여기서 그만큼 빼서 넣어 주세요.");
    }
    return new Suggestion(null, "NONE", null, null, null, null, false, "조건에 맞는 공시 금리가 아직 확인되지 않았어요. 직접 넣어 주세요.");
  }

  static boolean incomeFits(Map<String, String> c, Long income) {
    if (!c.containsKey("income_max") && !c.containsKey("income_min_excl")) return true;
    if (income == null) return false;
    if (c.containsKey("income_min_excl") && income <= Long.parseLong(c.get("income_min_excl"))) return false;
    return !c.containsKey("income_max") || income <= Long.parseLong(c.get("income_max"));
  }

  static String sourceName(String product) {
    return "BOGEUMJARI".equals(product) ? "한국주택금융공사" : "주택도시기금(국토교통부)";
  }
}
