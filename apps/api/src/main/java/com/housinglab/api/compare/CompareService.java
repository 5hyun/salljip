package com.housinglab.api.compare;

import com.housinglab.api.complex.PriceStats;
import com.housinglab.api.market.MarketSeries;
import com.housinglab.api.market.MarketSeriesRepository;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

@Service
public class CompareService {
  static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");
  static final List<String> ASSETS = List.of("KOSPI", "US_STOCK", "DEPOSIT");
  static final double DEFAULT_DEPOSIT_RATE = 3.0;
  static final double DEFAULT_LOAN_RATE = 3.5;
  static final double JEONSE_RATIO_ASSUMPTION = 0.55;

  private final JdbcTemplate jdbc;
  private final MarketSeriesRepository series;

  public CompareService(JdbcTemplate jdbc, MarketSeriesRepository series) {
    this.jdbc = jdbc;
    this.series = series;
  }

  public record Request(
      String complexId, BigDecimal areaM2, String startMonth,
      Long purchasePriceKrw, Long currentValueKrw, long equityKrw, Long loanKrw,
      Double loanRatePercent, Long jeonseDepositKrw, Long acquisitionCostKrw, Long holdingCostMonthlyKrw) {}

  /** kind: OBSERVED(실거래·공식 통계 관측값) / ESTIMATED(관측값으로 만든 추정) / ASSUMED(기본 가정) / USER(직접 입력) */
  public record Assumption(String key, String label, Object value, String kind, String note) {}

  public record RowView(String key, String label, boolean available, String missingReason, long finalNetWorthKrw, long gainKrw,
      double gainPercent, List<Long> yearlyNetWorthKrw, String basis) {}

  public record Response(String startMonth, String endMonth, int months, List<RowView> rows, List<Assumption> assumptions,
      long monthlyOutlayBuyKrw, long monthlyOutlayJeonseKrw, long jeonseLoanKrw, long buyerCashLeftKrw,
      List<String> sources, List<String> notices, String version) {}

  public Response compare(Request req) {
    YearMonth start;
    try {
      start = YearMonth.parse(req.startMonth());
    } catch (RuntimeException e) {
      throw new IllegalArgumentException("시작 연·월은 YYYY-MM 형식이어야 해요.");
    }
    if (start.isBefore(YearMonth.of(2006, 1))) throw new IllegalArgumentException("2006년 1월부터 비교할 수 있어요.");
    YearMonth wanted = YearMonth.now(SEOUL).minusMonths(1);
    // 한국은행 통계는 1~2개월 늦게 발표된다. 없는 달을 짐작해 채우지 않고, 계산 끝을 발표된 마지막 달로 맞춘다.
    YearMonth end = effectiveEnd(wanted, java.util.stream.Stream.of(MarketSeries.KOSPI, MarketSeries.US_STOCK, MarketSeries.USDKRW,
        MarketSeries.DEPOSIT_RATE).map(series::latestPeriod).toList());
    if (!start.isBefore(end)) throw new IllegalArgumentException("시작 달은 지난달보다 앞이어야 해요.");
    if (req.equityKrw() <= 0) throw new IllegalArgumentException("가진 돈을 넣어 주세요.");
    if (req.loanKrw() != null && req.loanKrw() < 0) throw new IllegalArgumentException("대출 가정은 0 이상이어야 해요.");
    int months = (end.getYear() - start.getYear()) * 12 + end.getMonthValue() - start.getMonthValue();

    var assumptions = new ArrayList<Assumption>();
    UUID complex = req.complexId() == null ? null : UUID.fromString(req.complexId());

    // 그때 가격
    Long p0 = req.purchasePriceKrw();
    if (p0 != null) assumptions.add(new Assumption("purchasePrice", "그때 집값", p0, "USER", null));
    else if (complex != null && req.areaM2() != null) {
      var prices = prices(complex, "SALE", req.areaM2(), start.minusMonths(3).atDay(1), start.plusMonths(3).atEndOfMonth());
      p0 = PriceStats.median(prices);
      if (p0 != null) assumptions.add(new Assumption("purchasePrice", "그때 집값", p0, "OBSERVED",
          "같은 단지·면적 " + start.minusMonths(3) + "~" + start.plusMonths(3) + " 실거래 " + prices.size() + "건의 가운데값"));
    }
    if (p0 == null) throw new IllegalArgumentException("그때 이 면적의 거래가 없어 그때 집값을 알 수 없어요. 직접 넣어 주세요.");

    // 지금 가격
    Long p1 = req.currentValueKrw();
    if (p1 != null) assumptions.add(new Assumption("currentValue", "지금 집값", p1, "USER", null));
    else if (complex != null && req.areaM2() != null) {
      var recent = prices(complex, "SALE", req.areaM2(), LocalDate.now(SEOUL).minusMonths(6), LocalDate.now(SEOUL));
      p1 = PriceStats.median(recent);
      if (p1 != null) assumptions.add(new Assumption("currentValue", "지금 집값", p1, "OBSERVED",
          "같은 단지·면적 최근 6개월 실거래 " + recent.size() + "건의 가운데값"));
    }

    // 전세보증금(그때)
    Long deposit = req.jeonseDepositKrw();
    if (deposit != null) assumptions.add(new Assumption("jeonseDeposit", "그때 전세보증금", deposit, "USER", null));
    else {
      Long observed = null;
      int n = 0;
      if (complex != null && req.areaM2() != null) {
        var jeonse = prices(complex, "JEONSE", req.areaM2(), start.minusMonths(3).atDay(1), start.plusMonths(3).atEndOfMonth());
        observed = PriceStats.median(jeonse);
        n = jeonse.size();
      }
      if (observed != null) {
        deposit = observed;
        assumptions.add(new Assumption("jeonseDeposit", "그때 전세보증금", deposit, "OBSERVED", "같은 단지·면적 그 무렵 전세 실거래 " + n + "건의 가운데값"));
      } else {
        deposit = Math.round(p0 * JEONSE_RATIO_ASSUMPTION / 1_000_000d) * 1_000_000L;
        assumptions.add(new Assumption("jeonseDeposit", "그때 전세보증금", deposit, "ASSUMED", "전세 실거래가 없어 집값의 55%로 가정"));
      }
    }

    // 대출 금리
    double loanRate;
    if (req.loanRatePercent() != null) {
      loanRate = req.loanRatePercent();
      assumptions.add(new Assumption("loanRate", "대출 금리(연)", loanRate, "USER", null));
    } else {
      var m = series.range(MarketSeries.MORTGAGE_RATE, start.toString(), start.toString());
      if (m.containsKey(start.toString())) {
        loanRate = m.get(start.toString());
        assumptions.add(new Assumption("loanRate", "대출 금리(연)", loanRate, "OBSERVED", start + " 예금은행 주택담보대출 평균 금리(한국은행)"));
      } else {
        loanRate = DEFAULT_LOAN_RATE;
        assumptions.add(new Assumption("loanRate", "대출 금리(연)", loanRate, "ASSUMED", "한국은행 자료가 없어 기본값으로 가정"));
      }
    }
    long acquisition = req.acquisitionCostKrw() != null ? req.acquisitionCostKrw() : acquisitionCost(p0);
    assumptions.add(new Assumption("acquisitionCost", "취득세 등", acquisition, req.acquisitionCostKrw() != null ? "USER" : "ASSUMED",
        req.acquisitionCostKrw() != null ? null : "1주택 기본 세율로 단순 계산(감면·중과 제외)"));
    long holding = req.holdingCostMonthlyKrw() != null ? req.holdingCostMonthlyKrw() : Math.round(p0 * 0.001 / 12);
    assumptions.add(new Assumption("holdingCost", "보유비(월)", holding, req.holdingCostMonthlyKrw() != null ? "USER" : "ASSUMED",
        req.holdingCostMonthlyKrw() != null ? null : "재산세 등을 집값의 연 0.1%로 가정"));
    assumptions.add(new Assumption("equity", "가진 돈", req.equityKrw(), "USER", null));
    // 대출을 비워 두면 모자란 만큼(집값 + 취득세 등 − 가진 돈)을 빌렸다고 본다.
    long loan = req.loanKrw() != null ? req.loanKrw() : Math.max(0, p0 + acquisition - req.equityKrw());
    assumptions.add(new Assumption("loan", "대출 가정", loan, req.loanKrw() != null ? "USER" : "ESTIMATED",
        req.loanKrw() != null ? "30년 원리금균등 상환" : "모자란 만큼 빌렸다고 가정 · 30년 원리금균등 상환"));

    // 자산 가격
    String from = start.toString(), to = end.toString();
    var kospi = levels(series.range(MarketSeries.KOSPI, from, to), start, months);
    var usd = levels(series.range(MarketSeries.US_STOCK, from, to), start, months);
    var fx = levels(series.range(MarketSeries.USDKRW, from, to), start, months);
    double[] usKrw = null;
    if (usd != null && fx != null) {
      usKrw = new double[months + 1];
      for (int i = 0; i <= months; i++) usKrw[i] = usd[i] * fx[i];
    }
    var depositRates = levels(series.range(MarketSeries.DEPOSIT_RATE, from, to), start, months);
    var notices = new ArrayList<String>();
    if (depositRates == null) {
      depositRates = new double[months + 1];
      java.util.Arrays.fill(depositRates, DEFAULT_DEPOSIT_RATE);
      assumptions.add(new Assumption("depositRate", "예금 금리(연)", DEFAULT_DEPOSIT_RATE, "ASSUMED", "한국은행 자료가 없어 기간 내내 연 3.0%로 가정"));
    } else {
      assumptions.add(new Assumption("depositRate", "예금 금리(연)", "달마다 다름", "OBSERVED", "예금은행 정기예금 신규취급액 금리(한국은행)"));
    }
    var assetLevels = new LinkedHashMap<String, double[]>();
    if (kospi != null) assetLevels.put("KOSPI", kospi);
    if (usKrw != null) assetLevels.put("US_STOCK", usKrw);

    var result = CompareEngine.run(new CompareEngine.Input(months, p0, p1, req.equityKrw(), loan, loanRate, 30, acquisition, holding,
        deposit, loanRate, assetLevels, depositRates), ASSETS);
    var rows = new ArrayList<RowView>();
    for (var r : result.rows()) rows.add(new RowView(r.key(), label(r.key()), r.available(), r.missingReason(), r.finalNetWorthKrw(),
        r.gainKrw(), r.gainPercent(), r.yearlyNetWorthKrw(), basis(r.key())));
    if (end.isBefore(wanted)) notices.add("한국은행 자료가 " + end.getYear() + "년 " + end.getMonthValue() + "월까지 발표돼서, 이번 계산은 그달까지예요.");
    notices.add("수수료·세금(양도세·배당세 등)과 배당은 빼고 계산했어요. 지수는 가격지수예요.");
    notices.add("과거에 이렇게 했다면의 결과일 뿐, 앞으로도 같다는 뜻이 아니에요.");
    notices.add("연도별 중간 값의 집값은 시작·끝 실거래 사이를 이은 추정이에요.");
    return new Response(start.toString(), end.toString(), months, rows, assumptions, result.monthlyOutlayBuyKrw(),
        result.monthlyOutlayJeonseKrw(), result.jeonseLoanKrw(), result.buyerCashLeftKrw(),
        List.of("국토교통부 실거래가 공개시스템", "한국은행 경제통계시스템(ECOS)"), notices, CompareEngine.VERSION);
  }

  List<Long> prices(UUID building, String type, BigDecimal area, LocalDate from, LocalDate to) {
    return jdbc.queryForList("""
        SELECT price_krw FROM trades WHERE building_id = ? AND trade_type = ? AND canceled_at IS NULL
           AND exclusive_area_m2 BETWEEN ? AND ? AND contract_date BETWEEN ? AND ?""",
        Long.class, building, type, area.subtract(BigDecimal.ONE), area.add(BigDecimal.ONE), from, to);
  }

  /** 필요한 시계열이 모두 있으면 그중 가장 이른 마지막 달까지만 계산한다(하나라도 아예 없으면 원래 끝 달 유지). */
  static YearMonth effectiveEnd(YearMonth wanted, List<String> latestPeriods) {
    if (latestPeriods.isEmpty() || latestPeriods.stream().anyMatch(p -> p == null)) return wanted;
    YearMonth earliest = latestPeriods.stream().map(YearMonth::parse).min(YearMonth::compareTo).orElseThrow();
    return earliest.isBefore(wanted) ? earliest : wanted;
  }

  /** 시작 달부터 months 개월의 값. 빠진 달이 하나라도 있으면 null(자료 없음으로 표시). */
  static double[] levels(Map<String, Double> values, YearMonth start, int months) {
    var out = new double[months + 1];
    for (int i = 0; i <= months; i++) {
      Double v = values.get(start.plusMonths(i).toString());
      if (v == null) return null;
      out[i] = v;
    }
    return out;
  }

  /** 1주택 취득세+지방교육세 단순 계산: 6억 이하 1%, 6~9억 (가격×2/3억−3)%, 9억 초과 3%. 교육세는 취득세의 10%. */
  static long acquisitionCost(long price) {
    double rate;
    if (price <= 600_000_000L) rate = 1.0;
    else if (price <= 900_000_000L) rate = Math.floor((price * 2.0 / 300_000_000L - 3) * 100) / 100;
    else rate = 3.0;
    long tax = Math.round(price * rate / 100);
    return tax + Math.round(tax * 0.1);
  }

  static String label(String key) {
    return switch (key) {
      case "BUY" -> "그 집을 샀다면";
      case "JEONSE_KOSPI" -> "전세 살며 KOSPI에 넣었다면";
      case "JEONSE_US_STOCK" -> "전세 살며 미국 주식에 넣었다면";
      case "JEONSE_DEPOSIT" -> "전세 살며 예금에 넣었다면";
      default -> key;
    };
  }

  static String basis(String key) {
    return switch (key) {
      case "BUY" -> "지금 집값 − 남은 대출 + 남은 현금(예금)";
      case "JEONSE_KOSPI" -> "돌려받을 전세금 − 전세대출 + KOSPI 평가액(월말 종가, 한국은행)";
      case "JEONSE_US_STOCK" -> "돌려받을 전세금 − 전세대출 + 미국 주가지수 평가액(원화 환산, 한국은행 국제 주요국 주가지수·환율)";
      case "JEONSE_DEPOSIT" -> "돌려받을 전세금 − 전세대출 + 정기예금(월복리, 한국은행 신규취급액 금리)";
      default -> "";
    };
  }
}
