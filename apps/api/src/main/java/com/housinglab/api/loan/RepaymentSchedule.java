package com.housinglab.api.loan;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;

/**
 * 결정론적 상환 스케줄. 원 단위 반올림, 마지막 달에서 잔액을 0으로 맞춘다.
 * 체증식은 한국주택금융공사가 증가율 산식을 공개하지 않아 계산하지 않는다(UnsupportedRepaymentException).
 */
public final class RepaymentSchedule {
  static final MathContext MC = MathContext.DECIMAL128;

  private RepaymentSchedule() {}

  public enum Repayment { EQUAL_PAYMENT, EQUAL_PRINCIPAL, GRADUATED }

  /** DSR·DTI 심사에서 1년 상환액을 무엇으로 보느냐(규정 PAYMENT_BASIS). */
  public enum PaymentBasis { FIRST_YEAR, LIFETIME_AVG }

  public record Month(int n, long payment, long principal, long interest, long balance) {}

  public record Schedule(List<Month> months, long totalInterest, long firstPayment, long lastPayment) {
    public long annualPayment(PaymentBasis basis) {
      if (months.isEmpty()) return 0;
      if (basis == PaymentBasis.FIRST_YEAR) {
        return months.stream().limit(12).mapToLong(Month::payment).sum();
      }
      long total = months.stream().mapToLong(Month::payment).sum();
      return BigDecimal.valueOf(total).multiply(BigDecimal.valueOf(12))
          .divide(BigDecimal.valueOf(months.size()), 0, RoundingMode.HALF_UP).longValue();
    }
  }

  public static final class UnsupportedRepaymentException extends RuntimeException {
    public UnsupportedRepaymentException(String message) { super(message); }
  }

  static BigDecimal monthlyRate(BigDecimal annualPercent) {
    return annualPercent.divide(BigDecimal.valueOf(1200), MC);
  }

  public static Schedule build(long principal, BigDecimal annualPercent, int months, Repayment repayment) {
    if (principal < 0 || months <= 0) throw new IllegalArgumentException("대출금과 기간을 확인해 주세요.");
    if (repayment == Repayment.GRADUATED) throw new UnsupportedRepaymentException("체증식은 공식 산식이 공개되지 않아 계산하지 않습니다.");
    var rate = monthlyRate(annualPercent);
    var list = new ArrayList<Month>(months);
    long balance = principal;
    long totalInterest = 0;
    long equalPayment = repayment == Repayment.EQUAL_PAYMENT ? equalPayment(principal, rate, months) : 0;
    long basePrincipal = principal / months;
    for (int n = 1; n <= months; n++) {
      long interest = BigDecimal.valueOf(balance).multiply(rate).setScale(0, RoundingMode.HALF_UP).longValue();
      long principalPart;
      if (n == months) principalPart = balance;
      else if (repayment == Repayment.EQUAL_PAYMENT) principalPart = Math.min(balance, Math.max(0, equalPayment - interest));
      else principalPart = Math.min(balance, basePrincipal);
      balance -= principalPart;
      totalInterest += interest;
      list.add(new Month(n, principalPart + interest, principalPart, interest, balance));
    }
    return new Schedule(List.copyOf(list), totalInterest, list.getFirst().payment(), list.getLast().payment());
  }

  static long equalPayment(long principal, BigDecimal rate, int months) {
    if (principal == 0) return 0;
    if (rate.signum() == 0) return BigDecimal.valueOf(principal).divide(BigDecimal.valueOf(months), 0, RoundingMode.HALF_UP).longValue();
    var factor = BigDecimal.ONE.add(rate).pow(months, MC);
    return BigDecimal.valueOf(principal).multiply(rate).multiply(factor)
        .divide(factor.subtract(BigDecimal.ONE), 0, RoundingMode.HALF_UP).longValue();
  }

  /**
   * 대출 1원당 연간 상환액(심사 기준). 상환액은 대출금에 비례하므로 허용 연간 상환액 ÷ 이 값 = 최대 대출금.
   */
  public static BigDecimal annualPaymentPerWon(BigDecimal annualPercent, int months, Repayment repayment, PaymentBasis basis) {
    if (repayment == Repayment.GRADUATED) throw new UnsupportedRepaymentException("체증식은 공식 산식이 공개되지 않아 계산하지 않습니다.");
    var m = monthlyRate(annualPercent);
    var n = BigDecimal.valueOf(months);
    if (repayment == Repayment.EQUAL_PAYMENT) {
      if (m.signum() == 0) return BigDecimal.valueOf(12).divide(n, MC);
      var factor = BigDecimal.ONE.add(m).pow(months, MC);
      return BigDecimal.valueOf(12).multiply(m).multiply(factor, MC).divide(factor.subtract(BigDecimal.ONE), MC);
    }
    if (basis == PaymentBasis.FIRST_YEAR) {
      // Σ_{k=1..12} [1/n + m·(1 − (k−1)/n)] = 12/n + m·(12 − 66/n)
      int k = Math.min(12, months);
      var sumIndex = BigDecimal.valueOf((long) k * (k - 1) / 2);
      return BigDecimal.valueOf(k).divide(n, MC).add(m.multiply(BigDecimal.valueOf(k).subtract(sumIndex.divide(n, MC)), MC));
    }
    // 전체 기간 평균: (1 + m·(n+1)/2) ÷ (n/12)
    var total = BigDecimal.ONE.add(m.multiply(n.add(BigDecimal.ONE), MC).divide(BigDecimal.valueOf(2), MC));
    return total.multiply(BigDecimal.valueOf(12), MC).divide(n, MC);
  }

  /** 허용 연간 상환액으로 빌릴 수 있는 최대 금액(원, 내림). */
  public static long maxPrincipal(long allowedAnnual, BigDecimal annualPercent, int months, Repayment repayment, PaymentBasis basis) {
    if (allowedAnnual <= 0) return 0;
    var unit = annualPaymentPerWon(annualPercent, months, repayment, basis);
    return BigDecimal.valueOf(allowedAnnual).divide(unit, 0, RoundingMode.DOWN).longValue();
  }
}
