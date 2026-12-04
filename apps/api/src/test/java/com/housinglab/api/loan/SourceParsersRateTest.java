package com.housinglab.api.loan;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class SourceParsersRateTest {
  @Test
  void readsLatestUloanRowFromRatePageText() {
    String text = """
        보금자리론 금리안내
        공시일 : 2026년 11월 3일
        구분 10년 15년 20년 30년 40년 50년
        u-보금자리론 4.15 4.25 4.30 4.35 4.40 4.45
        아낌e-보금자리론 4.05 4.15 4.20 4.25 4.30 4.35
        공시일 : 2026년 10월 1일
        u-보금자리론 4.05 4.15 4.20 4.25 4.30 4.35
        """;
    var rules = SourceParsers.hfRateTable(text);
    assertThat(rules).hasSize(6);
    assertThat(rules).allSatisfy(r -> {
      assertThat(r.product()).isEqualTo(LoanRule.Product.BOGEUMJARI);
      assertThat(r.effectiveFrom()).isEqualTo(LocalDate.of(2026, 11, 3));
      assertThat(r.status()).isEqualTo("draft");
    });
    assertThat(rules.get(0).conditions()).containsEntry("maturity", "10");
    assertThat(rules.get(0).valueNum()).isEqualByComparingTo("4.15");
    assertThat(rules.get(5).conditions()).containsEntry("maturity", "50");
    assertThat(rules.get(5).valueNum()).isEqualByComparingTo(new BigDecimal("4.45"));
  }

  @Test
  void refusesWhenTableShapeChanged() {
    assertThatThrownBy(() -> SourceParsers.hfRateTable("공시일 : 2026년 11월 3일\nu-보금자리론 4.15 4.25 문의"))
        .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("6개");
    assertThatThrownBy(() -> SourceParsers.hfRateTable("금리 안내 페이지"))
        .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("공시일");
  }

  @Test
  void didimdolApiBecomesDraftsPerMaturityAndIncomeBand() {
    var json = JsonMapper.builder().build().readTree("""
        {"response":{"body":{"items":{"item":[
          {"applyDy":"20260101","interest_10y_2000":"2.15","interest_10y_4000":"2.55","interest_10y_6000":"2.85",
           "interest_30y_2000":"2.45","interest_30y_4000":"2.85","interest_30y_6000":"3.15"},
          {"applyDy":"20250601","interest_10y_2000":"2.35"}
        ]}}}}""");
    var rules = SourceParsers.hfDidimdolRates(json);
    assertThat(rules).hasSize(6);
    assertThat(rules).allSatisfy(r -> {
      assertThat(r.product()).isEqualTo(LoanRule.Product.DIDIMDOL);
      assertThat(r.effectiveFrom()).isEqualTo(LocalDate.of(2026, 1, 1));
      assertThat(r.status()).isEqualTo("draft");
    });
    var band = rules.stream().filter(r -> "30".equals(r.conditions().get("maturity")) && "40000000".equals(r.conditions().get("income_max"))).findFirst().orElseThrow();
    assertThat(band.valueNum()).isEqualByComparingTo("2.85");
    assertThat(band.conditions()).containsEntry("income_min_excl", "20000000");
  }
}
