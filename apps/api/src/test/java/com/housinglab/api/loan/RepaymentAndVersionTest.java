package com.housinglab.api.loan;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.housinglab.api.loan.LoanRule.Item;
import com.housinglab.api.loan.LoanRule.Product;
import com.housinglab.api.loan.RepaymentSchedule.PaymentBasis;
import com.housinglab.api.loan.RepaymentSchedule.Repayment;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class RepaymentAndVersionTest {

  // ---------------------------------------------------------------- 상환 방식별 DSR 검증

  @Test
  void equalPaymentScheduleRepaysPrincipalAndMatchesClosedForm() {
    var s = RepaymentSchedule.build(300_000_000L, new BigDecimal("4.0"), 360, Repayment.EQUAL_PAYMENT);
    assertThat(s.months()).hasSize(360);
    assertThat(s.months().stream().mapToLong(RepaymentSchedule.Month::principal).sum()).isEqualTo(300_000_000L);
    assertThat(s.months().getLast().balance()).isZero();
    assertThat(s.firstPayment()).isEqualTo(1_432_246L); // 3억·4%·30년 원리금균등(널리 쓰이는 값)
    // 1원당 연간 상환액 × 대출금 ≈ 실제 첫해 상환액(원 단위 반올림 차이만)
    long unit = RepaymentSchedule.annualPaymentPerWon(new BigDecimal("4.0"), 360, Repayment.EQUAL_PAYMENT, PaymentBasis.FIRST_YEAR)
        .multiply(BigDecimal.valueOf(300_000_000L)).longValue();
    assertThat(Math.abs(unit - s.annualPayment(PaymentBasis.FIRST_YEAR))).isLessThanOrEqualTo(12);
  }

  @Test
  void equalPrincipalFirstYearAndLifetimeAverageDiffer() {
    var rate = new BigDecimal("4.0");
    var s = RepaymentSchedule.build(120_000_000L, rate, 120, Repayment.EQUAL_PRINCIPAL);
    assertThat(s.months().getFirst().principal()).isEqualTo(1_000_000L);
    assertThat(s.firstPayment()).isEqualTo(1_400_000L); // 원금 100만 + 이자 40만
    long first = s.annualPayment(PaymentBasis.FIRST_YEAR);
    long avg = s.annualPayment(PaymentBasis.LIFETIME_AVG);
    assertThat(first).isGreaterThan(avg);
    long unitFirst = RepaymentSchedule.annualPaymentPerWon(rate, 120, Repayment.EQUAL_PRINCIPAL, PaymentBasis.FIRST_YEAR)
        .multiply(BigDecimal.valueOf(120_000_000L)).longValue();
    long unitAvg = RepaymentSchedule.annualPaymentPerWon(rate, 120, Repayment.EQUAL_PRINCIPAL, PaymentBasis.LIFETIME_AVG)
        .multiply(BigDecimal.valueOf(120_000_000L)).longValue();
    assertThat(Math.abs(unitFirst - first)).isLessThanOrEqualTo(12);
    assertThat(Math.abs(unitAvg - avg)).isLessThanOrEqualTo(12);
  }

  @Test
  void maxPrincipalNeverExceedsAllowedAnnualPayment() {
    for (var repayment : new Repayment[] {Repayment.EQUAL_PAYMENT, Repayment.EQUAL_PRINCIPAL}) {
      for (var basis : PaymentBasis.values()) {
        for (var rate : new String[] {"0", "2.5", "4.75", "7.0"}) {
          long max = RepaymentSchedule.maxPrincipal(20_000_000L, new BigDecimal(rate), 360, repayment, basis);
          long actual = RepaymentSchedule.build(max, new BigDecimal(rate), 360, repayment).annualPayment(basis);
          assertThat(actual).as(repayment + " " + basis + " " + rate).isLessThanOrEqualTo(20_000_000L + 12);
        }
      }
    }
  }

  @Test
  void graduatedIsNotComputed() {
    assertThatThrownBy(() -> RepaymentSchedule.build(1L, BigDecimal.ONE, 12, Repayment.GRADUATED))
        .isInstanceOf(RepaymentSchedule.UnsupportedRepaymentException.class);
  }

  // ---------------------------------------------------------------- 규정 버전 재현

  static LoanRule rateRule(String value, String from) {
    Map<String, String> cond = new TreeMap<>(Map.of("income_min_excl", "40000000", "income_max", "70000000", "maturity", "30"));
    return new LoanRule(UUID.randomUUID(), Product.DIDIMDOL, Item.RATE_BASE, new BigDecimal(value), null, "%", cond,
        LocalDate.parse(from), null, "https://nhuf.molit.go.kr/", null, 1, "approved", "test");
  }

  @Test
  void pastResultsReproduceAfterNewRuleVersion() {
    var v1Rules = LoanRuleCsv.readSeed("approved");
    var v1 = new RuleSet("1", "h1", v1Rules);
    var request = new LoanEstimatorGoldenTest.Req().build();
    var asOf = LocalDate.parse("2026-11-24");
    var before = new LoanEstimator(v1, asOf).estimate(request, 0, null);

    // v2: 2026-12-01부터 디딤돌 금리가 바뀐 규정을 승인(옛 규정은 그대로 둔다)
    var v2Rules = new ArrayList<>(v1Rules);
    v2Rules.add(rateRule("3.95", "2026-12-01"));
    var v2 = new RuleSet("2", "h2", v2Rules);

    // 같은 버전(v1)으로 다시 계산하면 그대로
    assertThat(new LoanEstimator(v1, asOf).estimate(request, 0, null)).isEqualTo(before);
    // v2라도 기준일이 새 규정 시행 전이면 그대로
    var sameDay = new LoanEstimator(v2, asOf).estimate(request, 0, null);
    assertThat(sameDay.scenarios()).isEqualTo(before.scenarios());
    // 시행 후 기준일에는 새 금리
    var after = new LoanEstimator(v2, LocalDate.parse("2026-12-02")).estimate(request, 0, null);
    var didimdol = after.scenarios().stream().filter(x -> x.key().equals("DIDIMDOL")).findFirst().orElseThrow();
    assertThat(didimdol.rate().appliedPercent()).isEqualByComparingTo("3.95");
  }

  @Test
  void conflictingRulesAreReportedNotHidden() {
    var rules = new ArrayList<>(LoanRuleCsv.readSeed("approved"));
    var dup = rateRule("9.99", "2026-11-24");
    // 같은 구체성·같은 시행일인데 조건 표기만 같은 두 규정 → 최신 하나만 남는다(정정)
    rules.add(dup);
    var r = new LoanEstimator(new RuleSet("x", "x", rules), LocalDate.parse("2026-11-24"))
        .estimate(new LoanEstimatorGoldenTest.Req().build(), 0, null);
    var didimdol = r.scenarios().stream().filter(x -> x.key().equals("DIDIMDOL")).findFirst().orElseThrow();
    assertThat(didimdol.rate().appliedPercent().doubleValue()).isIn(3.80, 9.99);

    // 서로 다른 조건(구체성 같음)이 다른 값으로 겹치면 계산하지 않고 표시
    Map<String, String> other = new TreeMap<>(Map.of("income_max", "70000000", "first_time", "false", "maturity", "30"));
    rules.add(new LoanRule(UUID.randomUUID(), Product.DIDIMDOL, Item.RATE_BASE, new BigDecimal("1.11"), null, "%", other,
        LocalDate.parse("2026-01-01"), null, "https://x", null, 1, "approved", "conflict"));
    var conflicted = new LoanEstimator(new RuleSet("y", "y", rules), LocalDate.parse("2026-11-24"))
        .estimate(new LoanEstimatorGoldenTest.Req().build(), 0, null);
    var d2 = conflicted.scenarios().stream().filter(x -> x.key().equals("DIDIMDOL")).findFirst().orElseThrow();
    assertThat(d2.status()).isEqualTo("NEEDS_CHECK");
    assertThat(d2.checks()).anySatisfy(c -> assertThat(c.code()).isEqualTo("RULE_CONFLICT"));
  }

  @Test
  void seedFileIsValidAndHasNoUnknownKeys() {
    var rules = LoanRuleCsv.readSeed("draft");
    assertThat(rules).hasSizeGreaterThan(150);
    assertThat(rules).allSatisfy(r -> {
      assertThat(r.sourceUrl()).startsWith("http");
      assertThat(LoanRule.CONDITION_KEYS).containsAll(r.conditions().keySet());
    });
    assertThat(rules.stream().map(LoanRule::id).distinct().count()).isEqualTo(rules.size());
    assertThat(rules).noneSatisfy(r -> assertThat(r.item()).isEqualTo(Item.SENIOR_LIEN_RATIO));
  }
}
