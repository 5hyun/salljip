package com.housinglab.api.compare;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.YearMonth;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

class CompareEndMonthTest {
  @Test
  void endsAtEarliestPublishedMonthOfRequiredSeries() {
    var wanted = YearMonth.of(2026, 11);
    assertThat(CompareService.effectiveEnd(wanted, List.of("2026-10", "2026-10", "2026-11", "2026-10"))).isEqualTo(YearMonth.of(2026, 10));
    assertThat(CompareService.effectiveEnd(wanted, List.of("2026-11", "2026-12"))).isEqualTo(wanted);
    // 자료가 아예 없으면 끝 달을 줄이지 않는다(해당 줄은 '자료 연결 전'으로 표시)
    assertThat(CompareService.effectiveEnd(wanted, Arrays.asList("2026-09", null))).isEqualTo(wanted);
  }
}
