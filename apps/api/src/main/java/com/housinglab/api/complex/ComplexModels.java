package com.housinglab.api.complex;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

public final class ComplexModels {
  private ComplexModels() {}

  /** 전용면적 1㎡ = 0.3025평. 공급면적 기준 "평형"은 원천에 없어 전용면적 환산만 쓴다. */
  public static final BigDecimal PYEONG_PER_M2 = new BigDecimal("0.3025");
  public static final String SOURCE = "국토교통부 실거래가 공개시스템(공공데이터포털)";
  public static final String SOURCE_URL = "https://rt.molit.go.kr/";

  public record ComplexInfo(
      String id, String regionCode, String regionName, String name, String address, String umdName,
      Double longitude, Double latitude, Integer builtYear, String propertyType) {}

  public record AreaType(BigDecimal areaM2, BigDecimal pyeong, int saleCount, int jeonseCount, int monthlyCount, LocalDate lastTradeDate) {}

  public record TradeRow(
      String id, LocalDate contractDate, BigDecimal areaM2, BigDecimal pyeong, Integer floor, long priceKrw, long monthlyRentKrw,
      String tradeType, boolean canceled, LocalDate canceledOn, String dealKind, LocalDate registeredOn, String contractKind) {}

  /** 대표 가격: 최근 1건(관측값). 같은 면적 최근 3개월 중앙값은 보조 줄. 최고가는 같은 면적 기준. */
  public record PriceCard(
      String tradeType, TradeRow latest, Long median3mKrw, int median3mCount, LocalDate median3mFrom,
      Long maxPriceKrw, LocalDate maxPriceDate, Long diffFromMaxKrw) {}

  public record ComplexDetail(
      ComplexInfo info, List<AreaType> areas, PriceCard sale, PriceCard jeonse,
      int saleCount, int jeonseCount, int monthlyCount, String dataAsOf, String source, String sourceUrl) {}

  public record TradePage(List<TradeRow> items, int total, int page, int size, String dataAsOf, String source) {}

  public record SeriesPoint(LocalDate date, long priceKrw, BigDecimal areaM2, Integer floor) {}

  public record Series(String tradeType, List<SeriesPoint> points, String dataAsOf, String source) {}

  public record SearchComplex(String id, String name, String umdName, String regionName, Integer builtYear, Long latestSaleKrw, LocalDate latestSaleDate) {}

  public record SearchPlace(String umdName, String regionCode, String regionName, double longitude, double latitude, int complexCount) {}

  public record SearchSchool(String id, String name, String level, String address) {}

  public record SearchResult(List<SearchComplex> complexes, List<SearchPlace> places, List<SearchSchool> schools) {}

  public static BigDecimal pyeong(BigDecimal m2) {
    return m2 == null ? null : m2.multiply(PYEONG_PER_M2).setScale(1, java.math.RoundingMode.HALF_UP);
  }
}
