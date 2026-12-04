package com.housinglab.api.school;

import static com.housinglab.api.school.SchoolModels.*;

import com.housinglab.api.catalog.CatalogModels.Building;
import com.housinglab.api.catalog.JdbcCatalog;
import java.text.Collator;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/**
 * 지도 초등학교 레이어와 통학구역(배정 가능 학교) 조회.
 * 공식 위치·설립형태·통학구역만 내려준다(점수·순위 없음).
 * 통학구역은 공개 학구도 기준이며 실제 배정은 교육지원청 확인이 필요하다.
 */
@RestController
public class SchoolController {
  static final int MAX_RESULTS = 500;
  /** 서울 전체(약 경도 126.76~127.19, 위도 37.41~37.72)보다 넓은 범위는 확대를 요청한다. */
  static final double MAX_WIDTH_DEGREES = 0.45;
  static final double MAX_HEIGHT_DEGREES = 0.35;
  static final String SOURCE = "전국초중등학교위치표준데이터(교육부·한국교육시설안전원, 공공데이터포털)";
  static final String ZONE_SOURCE = "초등학교통학구역·학교학구도연계정보(한국교육시설안전원, 공공데이터포털)";
  /** 건물 위치(지번·단지 대표점)가 통학구역 경계에서 이만큼 가까우면 실제와 다를 수 있다고 알린다. */
  static final double NEAR_BOUNDARY_METERS = 30;
  /** 목록 정렬: 아파트 → 연립·다세대·빌라 → 오피스텔, 같은 유형은 이름순. */
  private static final List<String> TYPE_ORDER = List.of("APT", "ROW", "MULTI", "RH", "OFFI");
  private static final Collator KOREAN = Collator.getInstance(Locale.KOREAN);

  private final SchoolRepository repository;
  private final JdbcCatalog catalog;

  public SchoolController(SchoolRepository repository, JdbcCatalog catalog) {
    this.repository = repository;
    this.catalog = catalog;
  }

  /** 범위 안의 초등학교 핀. 중·고 데이터도 적재돼 있지만 지금은 초등학교만 보여준다. */
  @GetMapping({"/api/v1/schools", "/api/schools"})
  SchoolsResponse schools(@RequestParam String bbox, @RequestParam(required = false) String levels) {
    var bounds = parseBounds(bbox);
    // 지도는 초등학교만(기본). 단지 상세의 '걸어서 갈 수 있는 학교'는 levels=ELEMENTARY,MIDDLE,HIGH 로 부른다.
    var selected = EnumSet.of(SchoolLevel.ELEMENTARY);
    if (levels != null && !levels.isBlank()) {
      selected = EnumSet.noneOf(SchoolLevel.class);
      for (String level : levels.split(",")) {
        try {
          selected.add(SchoolLevel.valueOf(level.trim().toUpperCase(java.util.Locale.ROOT)));
        } catch (IllegalArgumentException e) {
          throw new IllegalArgumentException("levels는 ELEMENTARY, MIDDLE, HIGH 중에서 골라 주세요.");
        }
      }
    }
    String asOf = dataAsOf();
    if (bounds.width() > MAX_WIDTH_DEGREES || bounds.height() > MAX_HEIGHT_DEGREES) {
      return new SchoolsResponse(List.of(), true, false, asOf, SOURCE);
    }
    // 한 개 더 받아서 500개를 넘는지 확인한다.
    var found = repository.findInBounds(bounds, selected, MAX_RESULTS + 1);
    boolean limited = found.size() > MAX_RESULTS;
    return new SchoolsResponse(limited ? found.subList(0, MAX_RESULTS) : found, false, limited, asOf, SOURCE);
  }

  /** 건물이 든 통학구역의 배정 가능 초등학교. 공동통학구역이면 여러 곳. */
  @GetMapping("/api/v1/buildings/{buildingId}/schools")
  BuildingSchoolsResponse buildingSchools(@PathVariable String buildingId) {
    String asOf = zonesDataAsOf();
    var zone = repository.zoneOfBuilding(buildingId, NEAR_BOUNDARY_METERS);
    if (zone.isEmpty()) return new BuildingSchoolsResponse(buildingId, false, false, List.of(), asOf, ZONE_SOURCE);
    var schools = repository.schoolsOfZone(zone.get(), buildingId);
    return new BuildingSchoolsResponse(buildingId, true, zone.get().nearBoundary(), schools, asOf, ZONE_SOURCE);
  }

  /** 초등학교 통학구역(공동통학구역 포함) 안에 있는, 좌표가 확인된 건물. */
  @GetMapping("/api/v1/schools/{schoolId}/buildings")
  SchoolBuildingsResponse schoolBuildings(@PathVariable String schoolId) {
    var school = repository.findElementary(schoolId)
        .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "초등학교를 찾지 못했습니다."));
    String asOf = zonesDataAsOf();
    if (!repository.hasZone(schoolId)) return new SchoolBuildingsResponse(school, false, List.of(), asOf, ZONE_SOURCE);
    Map<String, Boolean> shared = repository.buildingIdsInZones(schoolId);
    var buildings = catalog.buildingsByIds(shared.keySet()).stream()
        .sorted(Comparator.comparingInt((Building b) -> typeRank(b.propertyType())).thenComparing(Building::name, KOREAN))
        .map(b -> new ZoneBuilding(b, shared.getOrDefault(b.id(), false)))
        .toList();
    return new SchoolBuildingsResponse(school, true, buildings, asOf, ZONE_SOURCE);
  }

  private static int typeRank(String propertyType) {
    int rank = TYPE_ORDER.indexOf(propertyType);
    return rank < 0 ? TYPE_ORDER.size() : rank;
  }

  private String zonesDataAsOf() {
    LocalDate value = repository.zonesDataAsOf();
    return value == null ? null : value.toString();
  }

  private String dataAsOf() {
    LocalDate value = repository.dataAsOf();
    return value == null ? null : value.toString();
  }

  static Bounds parseBounds(String bbox) {
    var parts = bbox.split(",");
    if (parts.length != 4) throw new IllegalArgumentException("bbox는 minLng,minLat,maxLng,maxLat 형식이어야 합니다.");
    double[] v = new double[4];
    try {
      for (int i = 0; i < 4; i++) v[i] = Double.parseDouble(parts[i].trim());
    } catch (NumberFormatException e) {
      throw new IllegalArgumentException("bbox 좌표는 숫자여야 합니다.");
    }
    for (double d : v) if (!Double.isFinite(d)) throw new IllegalArgumentException("bbox 좌표는 숫자여야 합니다.");
    if (v[0] >= v[2] || v[1] >= v[3]) throw new IllegalArgumentException("bbox의 최소값은 최대값보다 작아야 합니다.");
    if (v[0] < -180 || v[2] > 180 || v[1] < -90 || v[3] > 90) throw new IllegalArgumentException("bbox는 WGS84 경위도여야 합니다.");
    return new Bounds(v[0], v[1], v[2], v[3]);
  }
}
