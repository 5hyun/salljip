package com.housinglab.api.compare;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** 기대값은 엔진과 별도로 파이썬으로 같은 규칙을 계산한 값이다(검증 근거: docs/calc/compare.md). */
class CompareEngineTest {
  static double[] flat(int n, double v) { var a = new double[n]; Arrays.fill(a, v); return a; }

  static double[] linear(int months, double from, double to) {
    var a = new double[months + 1];
    for (int m = 0; m <= months; m++) a[m] = from + (to - from) * m / months;
    return a;
  }

  @Test
  void goldenRealistic() {
    var in = new CompareEngine.Input(60, 600_000_000L, 800_000_000L, 300_000_000L, 350_000_000L, 4.0, 30, 6_600_000L, 75_000L,
        330_000_000L, 4.0, Map.of("KOSPI", linear(60, 2000, 3000)), flat(61, 3.0));
    var r = CompareEngine.run(in, List.of("KOSPI", "DEPOSIT"));
    assertThat(r.monthlyLoanPaymentKrw()).isEqualTo(1_670_954L);
    assertThat(r.buyerCashLeftKrw()).isEqualTo(43_400_000L);
    assertThat(r.jeonseLoanKrw()).isEqualTo(30_000_000L);
    assertThat(r.jeonseInitialInvestKrw()).isZero();
    assertThat(row(r, "BUY").finalNetWorthKrw()).isEqualTo(533_847_872L);
    assertThat(row(r, "JEONSE_KOSPI").finalNetWorthKrw()).isEqualTo(419_717_309L);
    assertThat(row(r, "JEONSE_DEPOSIT").finalNetWorthKrw()).isEqualTo(406_405_515L);
    assertThat(row(r, "BUY").gainKrw()).isEqualTo(533_847_872L - 300_000_000L);
    assertThat(row(r, "BUY").yearlyNetWorthKrw()).hasSize(5);
  }

  @Test
  void zeroRatesAndFlatPricesAreEquivalent() {
    // 같은 돈이 양쪽에서 똑같이 나가면, 값이 안 변할 때 결과도 (반올림 차이만큼) 같아야 한다.
    var in = new CompareEngine.Input(24, 600_000_000L, 600_000_000L, 500_000_000L, 200_000_000L, 0, 30, 0, 0,
        300_000_000L, 0, Map.of("KOSPI", flat(25, 100)), flat(25, 0));
    var r = CompareEngine.run(in, List.of("KOSPI", "DEPOSIT"));
    assertThat(row(r, "BUY").finalNetWorthKrw()).isEqualTo(513_333_333L);
    assertThat(row(r, "JEONSE_DEPOSIT").finalNetWorthKrw()).isEqualTo(513_333_344L);
    assertThat(Math.abs(row(r, "BUY").finalNetWorthKrw() - row(r, "JEONSE_KOSPI").finalNetWorthKrw())).isLessThanOrEqualTo(24 * 1);
  }

  @Test
  void missingDataIsReportedNotInvented() {
    var in = new CompareEngine.Input(12, 500_000_000L, null, 300_000_000L, 200_000_000L, 4, 30, 0, 0,
        250_000_000L, 4, Map.of(), flat(13, 3));
    var r = CompareEngine.run(in, List.of("KOSPI", "DEPOSIT"));
    assertThat(row(r, "BUY").available()).isFalse();
    assertThat(row(r, "JEONSE_KOSPI").available()).isFalse();
    assertThat(row(r, "JEONSE_DEPOSIT").available()).isTrue();
  }

  @Test
  void rejectsUnaffordableInput() {
    var in = new CompareEngine.Input(12, 900_000_000L, 900_000_000L, 100_000_000L, 200_000_000L, 4, 30, 0, 0,
        300_000_000L, 4, Map.of(), flat(13, 3));
    assertThatThrownBy(() -> CompareEngine.run(in, List.of("DEPOSIT"))).isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void loanMathMatchesClosedForm() {
    assertThat(CompareEngine.monthlyPayment(300_000_000L, 4.0, 30)).isEqualTo(1_432_246L);
    assertThat(CompareEngine.balance(300_000_000L, 4.0, 30, 360)).isZero();
    assertThat(CompareEngine.balance(300_000_000L, 0, 30, 180)).isEqualTo(150_000_000d);
  }

  static CompareEngine.Row row(CompareEngine.Result r, String key) {
    return r.rows().stream().filter(x -> x.key().equals(key)).findFirst().orElseThrow();
  }
}
