package com.housinglab.api.school;

import static com.housinglab.api.school.SchoolModels.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.housinglab.api.catalog.CatalogModels.Building;
import com.housinglab.api.catalog.JdbcCatalog;
import com.housinglab.api.school.SchoolRepository.BuildingZone;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

class SchoolControllerTest {
  /** DB 없이 컨트롤러 로직만 검증한다. 실제 SQL은 SchoolRepositoryPostgisTest 에서 본다. */
  private static final class FakeRepository extends SchoolRepository {
    final List<SchoolPin> data = new ArrayList<>();
    int lastLimit;
    int calls;

    FakeRepository() { super(null); }

    @Override
    public List<SchoolPin> findInBounds(Bounds b, Collection<SchoolLevel> levels, int limit) {
      calls++;
      lastLimit = limit;
      return data.stream()
          .filter(s -> s.lng() >= b.west() && s.lng() <= b.east() && s.lat() >= b.south() && s.lat() <= b.north())
          .filter(s -> levels.contains(SchoolLevel.valueOf(s.level())))
          .limit(limit)
          .toList();
    }

    @Override
    public LocalDate dataAsOf() { return LocalDate.parse("2026-10-01"); }

    // 통학구역: 건물 id → 구역, 구역 → 학교, 학교 → 구역 안 건물
    final Map<String, BuildingZone> zoneByBuilding = new HashMap<>();
    final Map<String, List<AssignedSchool>> schoolsByZone = new HashMap<>();
    final Map<String, Map<String, Boolean>> buildingsBySchool = new HashMap<>();

    @Override
    public LocalDate zonesDataAsOf() { return LocalDate.parse("2026-09-20"); }

    @Override
    public Optional<BuildingZone> zoneOfBuilding(String buildingId, double boundaryMeters) {
      return Optional.ofNullable(zoneByBuilding.get(buildingId));
    }

    @Override
    public List<AssignedSchool> schoolsOfZone(BuildingZone zone, String buildingId) {
      return schoolsByZone.getOrDefault(zone.zoneId(), List.of());
    }

    @Override
    public Optional<SchoolPin> findElementary(String schoolId) {
      return data.stream().filter(s -> s.id().equals(schoolId) && s.level().equals("ELEMENTARY")).findFirst();
    }

    @Override
    public boolean hasZone(String schoolId) { return buildingsBySchool.containsKey(schoolId); }

    @Override
    public Map<String, Boolean> buildingIdsInZones(String schoolId) {
      return buildingsBySchool.getOrDefault(schoolId, Map.of());
    }
  }

  private static final class FakeCatalog extends JdbcCatalog {
    final List<Building> buildings = new ArrayList<>();

    FakeCatalog() { super(null); }

    @Override
    public List<Building> buildingsByIds(Collection<String> ids) {
      return buildings.stream().filter(b -> ids.contains(b.id())).toList();
    }
  }

  private static Building building(String id, String name, String type) {
    return new Building(id, "11350", name, "서울특별시 노원구", 127.06, 37.66, 0, 1990, type);
  }

  private static SchoolPin pin(String id, String level, double lng, double lat) {
    return new SchoolPin(id, id + "학교", level, "공립", "서울특별시 노원구 " + id, lat, lng);
  }

  private static final String NOWON = "127.04,37.62,127.10,37.69";

  @Test
  void returnsOnlySchoolsInsideBbox() {
    var repo = new FakeRepository();
    repo.data.add(pin("상계", "ELEMENTARY", 127.06, 37.66));
    repo.data.add(pin("강남", "ELEMENTARY", 127.03, 37.50));
    var response = new SchoolController(repo, null).schools(NOWON, null);

    assertThat(response.schools()).extracting(SchoolPin::id).containsExactly("상계");
    assertThat(response.zoomInRequired()).isFalse();
    assertThat(response.limited()).isFalse();
    assertThat(response.dataAsOf()).isEqualTo("2026-10-01");
    assertThat(response.source()).contains("전국초중등학교위치표준데이터");
  }

  @Test
  void returnsElementaryOnly() {
    var repo = new FakeRepository();
    repo.data.add(pin("초1", "ELEMENTARY", 127.06, 37.66));
    repo.data.add(pin("중1", "MIDDLE", 127.07, 37.66));
    repo.data.add(pin("고1", "HIGH", 127.08, 37.66));

    assertThat(new SchoolController(repo, null).schools(NOWON, null).schools()).extracting(SchoolPin::id).containsExactly("초1");
  }

  @Test
  void capsResultsAt500AndFlagsLimited() {
    var repo = new FakeRepository();
    for (int i = 0; i < 620; i++) repo.data.add(pin("s" + i, "ELEMENTARY", 127.05 + i * 0.00005, 37.65));
    var response = new SchoolController(repo, null).schools(NOWON, null);

    assertThat(repo.lastLimit).isEqualTo(501);
    assertThat(response.schools()).hasSize(500);
    assertThat(response.limited()).isTrue();
  }

  @Test
  void exactly500IsNotLimited() {
    var repo = new FakeRepository();
    for (int i = 0; i < 500; i++) repo.data.add(pin("s" + i, "ELEMENTARY", 127.05 + i * 0.00005, 37.65));
    var response = new SchoolController(repo, null).schools(NOWON, null);

    assertThat(response.schools()).hasSize(500);
    assertThat(response.limited()).isFalse();
  }

  @Test
  void bboxWiderThanSeoulRequiresZoomInWithoutQuerying() {
    var repo = new FakeRepository();
    repo.data.add(pin("상계", "ELEMENTARY", 127.06, 37.66));
    // 서울 전체(약 0.43 x 0.31도)보다 넓은 범위
    var response = new SchoolController(repo, null).schools("126.5,37.3,127.4,37.8", null);

    assertThat(response.zoomInRequired()).isTrue();
    assertThat(response.schools()).isEmpty();
    assertThat(repo.calls).isZero();
  }

  @Test
  void seoulSizedBboxIsStillAllowed() {
    var repo = new FakeRepository();
    repo.data.add(pin("상계", "ELEMENTARY", 127.06, 37.66));
    var response = new SchoolController(repo, null).schools("126.76,37.41,127.19,37.72", null);

    assertThat(response.zoomInRequired()).isFalse();
    assertThat(response.schools()).hasSize(1);
  }

  @Test
  void rejectsMalformedInput() {
    var controller = new SchoolController(new FakeRepository(), null);
    assertThatThrownBy(() -> controller.schools("127,37,128", null)).isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> controller.schools("a,b,c,d", null)).isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> controller.schools("127.1,37.6,127.0,37.7", null)).isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void buildingInOrdinaryZoneGetsOneSchool() {
    var repo = new FakeRepository();
    repo.zoneByBuilding.put("b1", new BuildingZone("Z1", "서울상원초통학구역", false, false));
    repo.schoolsByZone.put("Z1", List.of(new AssignedSchool(pin("상원초", "ELEMENTARY", 127.06, 37.66), "서울상원초통학구역", false, 240)));

    var response = new SchoolController(repo, new FakeCatalog()).buildingSchools("b1");

    assertThat(response.zoneFound()).isTrue();
    assertThat(response.nearBoundary()).isFalse();
    assertThat(response.schools()).singleElement().satisfies(s -> {
      assertThat(s.school().id()).isEqualTo("상원초");
      assertThat(s.distanceMeters()).isEqualTo(240);
    });
    assertThat(response.dataAsOf()).isEqualTo("2026-09-20");
    assertThat(response.source()).contains("초등학교통학구역");
  }

  @Test
  void sharedZoneNearBoundaryKeepsAllSchoolsAndFlags() {
    var repo = new FakeRepository();
    repo.zoneByBuilding.put("b1", new BuildingZone("Z2", "서울금옥초서울옥수초공동통학구역", true, true));
    repo.schoolsByZone.put("Z2", List.of(
        new AssignedSchool(pin("금옥초", "ELEMENTARY", 127.01, 37.55), "공동", true, 300),
        new AssignedSchool(pin("옥수초", "ELEMENTARY", 127.02, 37.55), "공동", true, 520)));

    var response = new SchoolController(repo, new FakeCatalog()).buildingSchools("b1");

    assertThat(response.nearBoundary()).isTrue();
    assertThat(response.schools()).extracting(s -> s.school().id()).containsExactly("금옥초", "옥수초");
    assertThat(response.schools()).allMatch(AssignedSchool::sharedZone);
  }

  @Test
  void buildingOutsideEveryZoneSaysSo() {
    var response = new SchoolController(new FakeRepository(), new FakeCatalog()).buildingSchools("nowhere");

    assertThat(response.zoneFound()).isFalse();
    assertThat(response.schools()).isEmpty();
  }

  @Test
  void schoolListsBuildingsApartmentsFirstThenByName() {
    var repo = new FakeRepository();
    repo.data.add(pin("상원초", "ELEMENTARY", 127.06, 37.66));
    var inZone = new LinkedHashMap<String, Boolean>();
    inZone.put("v1", false);
    inZone.put("a2", false);
    inZone.put("a1", true);
    repo.buildingsBySchool.put("상원초", inZone);
    var catalog = new FakeCatalog();
    catalog.buildings.add(building("v1", "가나빌라", "MULTI"));
    catalog.buildings.add(building("a2", "상계주공13", "APT"));
    catalog.buildings.add(building("a1", "상계주공12", "APT"));

    var response = new SchoolController(repo, catalog).schoolBuildings("상원초");

    assertThat(response.zoneFound()).isTrue();
    assertThat(response.school().id()).isEqualTo("상원초");
    assertThat(response.buildings()).extracting(b -> b.building().id()).containsExactly("a1", "a2", "v1");
    assertThat(response.buildings().getFirst().sharedZone()).isTrue();
  }

  @Test
  void schoolWithoutZoneIsReportedNotFailed() {
    var repo = new FakeRepository();
    repo.data.add(pin("사립초", "ELEMENTARY", 127.06, 37.66));

    var response = new SchoolController(repo, new FakeCatalog()).schoolBuildings("사립초");

    assertThat(response.zoneFound()).isFalse();
    assertThat(response.buildings()).isEmpty();
  }

  @Test
  void unknownOrNonElementarySchoolIs404() {
    var repo = new FakeRepository();
    repo.data.add(pin("중1", "MIDDLE", 127.06, 37.66));
    var controller = new SchoolController(repo, new FakeCatalog());

    assertThatThrownBy(() -> controller.schoolBuildings("중1")).isInstanceOf(ResponseStatusException.class);
    assertThatThrownBy(() -> controller.schoolBuildings("없음")).isInstanceOf(ResponseStatusException.class);
  }
}
