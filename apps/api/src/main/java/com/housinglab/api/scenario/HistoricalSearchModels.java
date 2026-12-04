package com.housinglab.api.scenario;

import com.housinglab.api.catalog.CatalogModels.Candidate;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

public final class HistoricalSearchModels {
  private HistoricalSearchModels() {}
  public record Period(@NotNull LocalDate from, @NotNull LocalDate to) {}
  public record Area(@NotNull @Min(1) BigDecimal min, @NotNull @Max(300) BigDecimal max) {}
  public record Request(
      @Valid @NotNull Period period,
      @NotEmpty List<String> regionCodes,
      @PositiveOrZero long equityKrw,
      @PositiveOrZero long assumedLoanKrw,
      @PositiveOrZero long acquisitionCostKrw,
      @Valid @NotNull Area areaM2,
      String sort,
      @Min(1) @Max(100) int limit,
      String cursor) {}
  public record Response(
      List<Candidate> results,
      Map<String, Object> assumptions,
      Instant dataAsOf,
      List<Map<String, String>> sources,
      List<String> warnings,
      String nextCursor,
      String calculationVersion,
      Distribution distribution) {}
  /**
   * 후보 전체(표시 개수 제한과 무관)의 변화율 분포. buckets 는 고정 구간별 단지 수, noComparison 은 요즘 거래가 없어 비교 못 한 곳.
   * 가장 많이 오른 곳만 보여 주지 않도록 화면은 이 분포를 함께 그린다.
   */
  public record Distribution(int total, int increased, int decreased, BigDecimal medianChangePercent,
      List<Bucket> buckets, int noComparison, int comparedCount) {}

  /** [fromPercent, toPercent) 구간. 끝 구간은 null 로 열려 있다. */
  public record Bucket(Integer fromPercent, Integer toPercent, int count) {}

  static final int[] BUCKET_EDGES = {-20, -10, 0, 10, 20, 40, 70};

  public static List<Bucket> buckets(List<BigDecimal> changes) {
    var result = new java.util.ArrayList<Bucket>();
    for (int i = 0; i <= BUCKET_EDGES.length; i++) {
      Integer from = i == 0 ? null : BUCKET_EDGES[i - 1];
      Integer to = i == BUCKET_EDGES.length ? null : BUCKET_EDGES[i];
      int count = (int) changes.stream().filter(c -> (from == null || c.compareTo(BigDecimal.valueOf(from)) >= 0)
          && (to == null || c.compareTo(BigDecimal.valueOf(to)) < 0)).count();
      result.add(new Bucket(from, to, count));
    }
    return result;
  }
}
