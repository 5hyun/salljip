package com.housinglab.api.school;

import com.housinglab.api.school.SchoolModels.SchoolLevel;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.Map;

/** 표준데이터 한 행을 적재용 값으로 정리한다. */
public record SchoolLocationRecord(
    String schoolId,
    String name,
    String levelLabel,
    String foundingType,
    String operationStatus,
    String address,
    String educationOfficeName,
    String educationOfficeCode,
    Double x,
    Double y,
    LocalDate referenceDate) {

  /** 좌표 판정 결과. */
  public enum CoordinateKind { WGS84, WGS84_SWAPPED, PROJECTED, INVALID }

  static final String SEOUL_OFFICE_CODE = "7010000";

  public static SchoolLocationRecord from(Map<String, String> item) {
    String road = item.getOrDefault("rdnmadr", "");
    String lot = item.getOrDefault("lnmadr", "");
    return new SchoolLocationRecord(
        item.getOrDefault("schoolId", "").trim(),
        item.getOrDefault("schoolNm", "").trim(),
        item.getOrDefault("schoolSe", "").trim(),
        blankToNull(item.get("fondType")),
        item.getOrDefault("operSttus", "").trim(),
        !road.isBlank() ? road.trim() : blankToNull(lot),
        item.getOrDefault("cddcNm", "").trim(),
        item.getOrDefault("cddcCode", "").trim(),
        parseDouble(item.get("longitude")),
        parseDouble(item.get("latitude")),
        parseDate(item.get("referenceDate")));
  }

  public SchoolLevel level() { return SchoolLevel.fromSource(levelLabel); }

  public boolean operating() { return "운영".equals(operationStatus); }

  public boolean seoul() {
    return SEOUL_OFFICE_CODE.equals(educationOfficeCode)
        || educationOfficeName.startsWith("서울")
        || (address != null && address.startsWith("서울"));
  }

  /**
   * 표준데이터는 위도·경도(WGS84)로 오지만, 값이 뒤바뀌었거나 평면좌표(미터)로 오면 따로 처리한다.
   * 한반도 범위: 경도 124~132.5, 위도 33~39.5.
   */
  public CoordinateKind coordinateKind() {
    if (x == null || y == null) return CoordinateKind.INVALID;
    if (inKoreaLng(x) && inKoreaLat(y)) return CoordinateKind.WGS84;
    if (inKoreaLng(y) && inKoreaLat(x)) return CoordinateKind.WGS84_SWAPPED;
    if (Math.abs(x) > 1000 && Math.abs(y) > 1000) return CoordinateKind.PROJECTED;
    return CoordinateKind.INVALID;
  }

  static boolean inKoreaLng(double value) { return value >= 124 && value <= 132.5; }

  static boolean inKoreaLat(double value) { return value >= 33 && value <= 39.5; }

  private static String blankToNull(String value) {
    return value == null || value.isBlank() ? null : value.trim();
  }

  private static Double parseDouble(String value) {
    if (value == null || value.isBlank()) return null;
    try {
      return Double.parseDouble(value.trim());
    } catch (NumberFormatException e) {
      return null;
    }
  }

  private static LocalDate parseDate(String value) {
    if (value == null || value.isBlank()) return null;
    try {
      return LocalDate.parse(value.trim());
    } catch (DateTimeParseException e) {
      return null;
    }
  }
}
