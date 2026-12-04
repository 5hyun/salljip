package com.housinglab.api.compare;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 매수 vs 전세+투자 비교. 같은 기간·같은 처음 돈·같은 달마다 나가는 돈으로 맞춘 결정적 계산.
 *
 * <p>규칙
 * <ul>
 *   <li>매수: 집값 P0 + 취득비 = 가진 돈 일부 + 대출 L. 남는 현금은 정기예금으로 굴린다.
 *       매달 나가는 돈 = 대출 원리금(원리금균등) + 보유비. 끝 가치 = 지금 가격 P1 − 남은 대출 + 예금.</li>
 *   <li>전세+투자: 전세보증금 D 를 가진 돈으로 내고, 모자라면 전세대출(이자만). 남는 현금은 처음에 그 자산에 넣는다.
 *       매달 매수 쪽보다 덜 나가는 만큼을 그 달 그 자산에 넣는다(더 나가면 매수 쪽이 그만큼 예금에 넣는다).
 *       끝 가치 = D − 전세대출 + 투자 평가액.</li>
 *   <li>수수료·세금(양도세·배당세 등)과 배당은 넣지 않는다. 지수는 가격지수다.</li>
 * </ul>
 * 숫자를 만들거나 판단하지 않는다. 결과는 금액과 % 만 돌려준다.
 */
public final class CompareEngine {
  private CompareEngine() {}

  public static final String VERSION = "compare-1";

  /**
   * @param months        비교 기간(개월). 시작 달 = 0, 끝 달 = months
   * @param assetLevels   자산 키 → 길이 months+1 의 월별 가격(원화 환산). 예금은 아래 depositRates 로 계산
   * @param depositRates  길이 months+1 의 연 이자율(%) — 해당 달 신규 정기예금 금리
   */
  public record Input(
      int months, long purchasePriceKrw, Long currentValueKrw, long equityKrw, long loanKrw,
      double loanRatePercent, int loanYears, long acquisitionCostKrw, long holdingCostMonthlyKrw,
      long jeonseDepositKrw, double jeonseLoanRatePercent,
      Map<String, double[]> assetLevels, double[] depositRates) {}

  public record Row(String key, boolean available, String missingReason, long finalNetWorthKrw, long gainKrw, double gainPercent,
      List<Long> yearlyNetWorthKrw) {}

  public record Result(List<Row> rows, long buyerCashLeftKrw, long jeonseLoanKrw, long jeonseInitialInvestKrw,
      long monthlyLoanPaymentKrw, long monthlyOutlayBuyKrw, long monthlyOutlayJeonseKrw, String version) {}

  public static Result run(Input in, List<String> assetKeys) {
    if (in.months() < 1) throw new IllegalArgumentException("비교 기간은 1개월 이상이어야 해요.");
    if (in.purchasePriceKrw() <= 0 || in.equityKrw() < 0 || in.loanKrw() < 0) throw new IllegalArgumentException("금액을 확인해 주세요.");
    long need = in.purchasePriceKrw() + in.acquisitionCostKrw() - in.loanKrw();
    if (need > in.equityKrw()) throw new IllegalArgumentException("가진 돈과 대출을 합쳐도 집값과 취득비보다 적어요.");
    if (in.depositRates() == null || in.depositRates().length != in.months() + 1) {
      throw new IllegalArgumentException("예금 금리 자료가 기간과 맞지 않아요.");
    }
    long buyerCash = in.equityKrw() - need;
    long payment = monthlyPayment(in.loanKrw(), in.loanRatePercent(), in.loanYears());
    long outlayBuy = payment + in.holdingCostMonthlyKrw();
    long jeonseLoan = Math.max(0, in.jeonseDepositKrw() - in.equityKrw());
    long jeonseInvest0 = Math.max(0, in.equityKrw() - in.jeonseDepositKrw());
    long outlayJeonse = Math.round(jeonseLoan * in.jeonseLoanRatePercent() / 100.0 / 12.0);
    long diff = outlayBuy - outlayJeonse; // 양수면 전세 쪽이 그만큼 더 투자, 음수면 매수 쪽이 예금

    var rows = new ArrayList<Row>();
    // 매수
    if (in.currentValueKrw() == null) {
      rows.add(new Row("BUY", false, "최근 비슷한 면적 거래가 없어 지금 가격을 알 수 없어요.", 0, 0, 0, List.of()));
    } else {
      double deposit = buyerCash;
      var yearly = new ArrayList<Long>();
      for (int m = 1; m <= in.months(); m++) {
        deposit *= 1 + in.depositRates()[m - 1] / 100.0 / 12.0;
        if (diff < 0) deposit += -diff;
        if (m % 12 == 0 && m < in.months()) {
          long value = interpolate(in.purchasePriceKrw(), in.currentValueKrw(), m, in.months());
          yearly.add(Math.round(value - balance(in.loanKrw(), in.loanRatePercent(), in.loanYears(), m) + deposit));
        }
      }
      long finalValue = Math.round(in.currentValueKrw() - balance(in.loanKrw(), in.loanRatePercent(), in.loanYears(), in.months()) + deposit);
      yearly.add(finalValue);
      rows.add(row("BUY", finalValue, in.equityKrw(), yearly));
    }
    // 전세 + 각 자산
    for (String key : assetKeys) {
      double[] levels = key.equals("DEPOSIT") ? null : in.assetLevels() == null ? null : in.assetLevels().get(key);
      if (!key.equals("DEPOSIT") && (levels == null || levels.length != in.months() + 1 || hasGap(levels))) {
        rows.add(new Row("JEONSE_" + key, false, "이 기간의 자산 가격 자료가 없어요.", 0, 0, 0, List.of()));
        continue;
      }
      double units = 0, depositValue = 0;
      if (key.equals("DEPOSIT")) depositValue = jeonseInvest0;
      else units = jeonseInvest0 / levels[0];
      var yearly = new ArrayList<Long>();
      for (int m = 1; m <= in.months(); m++) {
        if (key.equals("DEPOSIT")) {
          depositValue *= 1 + in.depositRates()[m - 1] / 100.0 / 12.0;
          if (diff > 0) depositValue += diff;
        } else if (diff > 0) {
          units += diff / levels[m];
        }
        if (m % 12 == 0 && m < in.months()) {
          double invest = key.equals("DEPOSIT") ? depositValue : units * levels[m];
          yearly.add(Math.round(in.jeonseDepositKrw() - jeonseLoan + invest));
        }
      }
      double invest = key.equals("DEPOSIT") ? depositValue : units * levels[in.months()];
      long finalValue = Math.round(in.jeonseDepositKrw() - jeonseLoan + invest);
      yearly.add(finalValue);
      rows.add(row("JEONSE_" + key, finalValue, in.equityKrw(), yearly));
    }
    return new Result(List.copyOf(rows), buyerCash, jeonseLoan, jeonseInvest0, payment, outlayBuy, outlayJeonse, VERSION);
  }

  static Row row(String key, long finalValue, long equity, List<Long> yearly) {
    long gain = finalValue - equity;
    double pct = equity == 0 ? 0 : Math.round(gain * 10000.0 / equity) / 100.0;
    return new Row(key, true, null, finalValue, gain, pct, List.copyOf(yearly));
  }

  /** 원리금균등 월 상환액(원). 금리 0이면 원금/개월. */
  public static long monthlyPayment(long principal, double annualRatePercent, int years) {
    if (principal <= 0) return 0;
    int n = years * 12;
    double r = annualRatePercent / 100.0 / 12.0;
    if (r == 0) return Math.round((double) principal / n);
    return Math.round(principal * r / (1 - Math.pow(1 + r, -n)));
  }

  /** m개월 상환 뒤 남은 원금. */
  public static double balance(long principal, double annualRatePercent, int years, int paidMonths) {
    if (principal <= 0) return 0;
    int n = years * 12;
    if (paidMonths >= n) return 0;
    double r = annualRatePercent / 100.0 / 12.0;
    if (r == 0) return principal * (1 - (double) paidMonths / n);
    double pmt = principal * r / (1 - Math.pow(1 + r, -n));
    return principal * Math.pow(1 + r, paidMonths) - pmt * (Math.pow(1 + r, paidMonths) - 1) / r;
  }

  /** 연도별 경로 표시용 집값(시작·끝만 관측값이라 중간은 직선 보간 — 화면에 "중간 값은 추정"으로 표시). */
  static long interpolate(long start, long end, int m, int months) {
    return Math.round(start + (end - start) * ((double) m / months));
  }

  static boolean hasGap(double[] levels) {
    for (double v : levels) if (!(v > 0) || Double.isNaN(v)) return true;
    return false;
  }
}
