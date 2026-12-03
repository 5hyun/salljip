package com.housinglab.api.regionprice;

import java.util.Arrays;
import java.util.Optional;

public final class RegionPriceModels {
  private RegionPriceModels() {}

  public static final String MEDIAN_TABLE = "A_2024_00062"; // 아파트 중위매매가격(천원)
  public static final String MEAN_TABLE = "A_2024_00060";   // 아파트 평균매매가격(천원)
  public static final String SOURCE = "한국부동산원 전국주택가격동향조사(R-ONE)";
  public static final String SOURCE_URL = "https://www.reb.or.kr/r-one/";
  public static final String NOTE = "표본조사로 낸 시세예요. 실제 거래가와 다를 수 있고, 한국부동산원도 평균·중위 가격은 참고용으로 안내해요.";

  /** R-ONE 분류 ID(CLS_ID)와 우리 시군구 코드 앞 두 자리. */
  public enum Region {
    SEOUL("서울", "500008", "11"),
    GYEONGGI("경기", "500009", "41"),
    INCHEON("인천", "500010", "28");

    private final String label;
    private final String clsId;
    private final String sidoPrefix;

    Region(String label, String clsId, String sidoPrefix) {
      this.label = label;
      this.clsId = clsId;
      this.sidoPrefix = sidoPrefix;
    }

    public String label() { return label; }
    public String clsId() { return clsId; }

    public static Optional<Region> fromRegionCode(String regionCode) {
      if (regionCode == null || regionCode.length() < 2) return Optional.empty();
      return Arrays.stream(values()).filter(r -> regionCode.startsWith(r.sidoPrefix)).findFirst();
    }
  }

  /** 한 달치 값. 금액은 원 단위(만원 단위로 맞춤). */
  public record MonthValue(String month, Long medianKrw, Long meanKrw) {}

  public record RegionPrice(
      String region, String label, String month, Long medianKrw, Long meanKrw,
      String previousMonth, Long previousMedianKrw, Long previousMeanKrw,
      String source, String sourceUrl, String note) {}

  public record RegionPriceResponse(boolean available, RegionPrice price, String message) {}
}
