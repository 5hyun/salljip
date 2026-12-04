package com.housinglab.api.complex;

import java.util.List;

/** 결정적 통계 함수(테스트 대상). */
public final class PriceStats {
  private PriceStats() {}

  /** 중앙값. 짝수 개면 가운데 두 값의 평균을 원 단위로 내림. 비어 있으면 null. */
  public static Long median(List<Long> values) {
    if (values == null || values.isEmpty()) return null;
    var sorted = values.stream().sorted().toList();
    int n = sorted.size();
    if (n % 2 == 1) return sorted.get(n / 2);
    return Math.floorDiv(sorted.get(n / 2 - 1) + sorted.get(n / 2), 2L);
  }
}
