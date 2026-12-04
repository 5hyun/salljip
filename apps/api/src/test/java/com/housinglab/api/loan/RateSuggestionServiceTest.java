package com.housinglab.api.loan;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import org.junit.jupiter.api.Test;

class RateSuggestionServiceTest {
  @Test
  void incomeBandMatching() {
    var band = Map.of("income_min_excl", "20000000", "income_max", "40000000");
    assertThat(RateSuggestionService.incomeFits(band, 20_000_000L)).isFalse();
    assertThat(RateSuggestionService.incomeFits(band, 20_000_001L)).isTrue();
    assertThat(RateSuggestionService.incomeFits(band, 40_000_000L)).isTrue();
    assertThat(RateSuggestionService.incomeFits(band, 40_000_001L)).isFalse();
    // 소득을 모르면 소득 구간이 있는 금리는 고르지 않는다
    assertThat(RateSuggestionService.incomeFits(band, null)).isFalse();
    assertThat(RateSuggestionService.incomeFits(Map.of("maturity", "30"), null)).isTrue();
  }
}
