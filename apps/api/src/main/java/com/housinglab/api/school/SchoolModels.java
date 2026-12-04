package com.housinglab.api.school;

import com.housinglab.api.catalog.CatalogModels.Building;
import java.util.List;

public final class SchoolModels {
  private SchoolModels() {}

  /** 학교급. 이번 범위는 초·중·고만 다룬다(유치원·특수·각종학교 등 제외). */
  public enum SchoolLevel {
    ELEMENTARY("초등학교"),
    MIDDLE("중학교"),
    HIGH("고등학교");

    private final String sourceLabel;

    SchoolLevel(String sourceLabel) {
      this.sourceLabel = sourceLabel;
    }

    /** 표준데이터 학교급구분 값(초등학교/중학교/고등학교). 그 외는 null. */
    public static SchoolLevel fromSource(String value) {
      if (value == null) return null;
      for (var level : values()) if (level.sourceLabel.equals(value.trim())) return level;
      return null;
    }
  }

  /** 지도 핀 하나. 점수·순위 같은 평가 값은 두지 않는다. */
  public record SchoolPin(
      String id, String name, String level, String foundingType, String address,
      double lat, double lng, boolean innovation) {
    public SchoolPin(String id, String name, String level, String foundingType, String address, double lat, double lng) {
      this(id, name, level, foundingType, address, lat, lng, false);
    }
  }

  /** 건물에서 본 배정 가능 초등학교 하나. 공동통학구역이면 같은 건물에 여러 곳이 온다. */
  public record AssignedSchool(SchoolPin school, String zoneName, boolean sharedZone, int distanceMeters) {}

  /**
   * 건물 한 곳의 배정 가능 초등학교.
   * zoneFound=false 면 건물 위치가 어느 통학구역에도 들지 않는다(위치 오차 등).
   * nearBoundary=true 면 건물 위치가 통학구역 경계에서 가까워 실제와 다를 수 있다.
   */
  public record BuildingSchoolsResponse(
      String buildingId, boolean zoneFound, boolean nearBoundary, List<AssignedSchool> schools,
      String dataAsOf, String source) {}

  /** 학교에서 본 통학구역 안 건물 하나. 공동통학구역에 들면 sharedZone=true. */
  public record ZoneBuilding(Building building, boolean sharedZone) {}

  public record SchoolBuildingsResponse(
      SchoolPin school, boolean zoneFound, List<ZoneBuilding> buildings, String dataAsOf, String source) {}

  public record SchoolsResponse(
      List<SchoolPin> schools,
      boolean zoomInRequired,
      boolean limited,
      String dataAsOf,
      String source) {}

  /** west,south,east,north (WGS84). */
  public record Bounds(double west, double south, double east, double north) {
    public double width() { return east - west; }

    public double height() { return north - south; }
  }
}
