package com.housinglab.api.school;

import static com.housinglab.api.school.SchoolModels.*;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.EnumSet;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;

/**
 * 실제 PostGIS에서 bbox·학교급·개수 제한·통학구역 SQL을 확인한다(V5·V9 마이그레이션이 적용된 DB 필요).
 * 기본 테스트에서는 건너뛰고, 아래처럼 켤 때만 돈다. 모든 변경은 롤백한다.
 * POSTGIS_TEST_URL=jdbc:postgresql://localhost:15432/housing_lab POSTGIS_TEST_USER=housing_lab POSTGIS_TEST_PASSWORD=... ./gradlew test
 */
@EnabledIfEnvironmentVariable(named = "POSTGIS_TEST_URL", matches = ".+")
class SchoolRepositoryPostgisTest {
  private SingleConnectionDataSource dataSource;
  private JdbcTemplate jdbc;
  private SchoolRepository repository;
  private static final Bounds AREA = new Bounds(130.000, 38.000, 130.010, 38.010); // 실제 학교가 없는 바다 위 시험 구역

  @BeforeEach
  void setUp() throws Exception {
    var base = new DriverManagerDataSource(System.getenv("POSTGIS_TEST_URL"),
        System.getenv().getOrDefault("POSTGIS_TEST_USER", "housing_lab"),
        System.getenv().getOrDefault("POSTGIS_TEST_PASSWORD", "housing_lab"));
    dataSource = new SingleConnectionDataSource(base.getConnection(), true);
    dataSource.getConnection().setAutoCommit(false);
    jdbc = new JdbcTemplate(dataSource);
    repository = new SchoolRepository(jdbc);
  }

  @AfterEach
  void tearDown() throws Exception {
    dataSource.getConnection().rollback();
    dataSource.destroy();
  }

  private UUID insert(String name, String level, double lng, double lat) {
    var id = UUID.randomUUID();
    jdbc.update("""
        INSERT INTO schools(id, source_school_id, name, level, founding_type, address, geom, source, data_as_of)
        VALUES (?, ?, ?, ?, '공립', '시험 주소', ST_SetSRID(ST_MakePoint(?, ?), 4326), 'TEST', DATE '2026-10-01')""",
        id, "T" + id.toString().substring(0, 8), name, level, lng, lat);
    return id;
  }

  @Test
  void returnsOnlyRowsInsideBboxAndSelectedLevels() {
    insert("안초", "ELEMENTARY", 130.005, 38.005);
    insert("안중", "MIDDLE", 130.006, 38.005);
    insert("밖초", "ELEMENTARY", 130.050, 38.005);

    assertThat(repository.findInBounds(AREA, EnumSet.of(SchoolLevel.ELEMENTARY), 10))
        .extracting(SchoolPin::name).containsExactly("안초");
    assertThat(repository.findInBounds(AREA, EnumSet.allOf(SchoolLevel.class), 10))
        .extracting(SchoolPin::name).containsExactlyInAnyOrder("안초", "안중");
  }

  @Test
  void appliesLimitKeepingCenterFirst() {
    insert("가운데", "HIGH", 130.005, 38.005);
    for (int i = 0; i < 5; i++) insert("가장자리" + i, "HIGH", 130.0001 + i * 0.0001, 38.0001);

    var found = repository.findInBounds(AREA, EnumSet.of(SchoolLevel.HIGH), 3);

    assertThat(found).hasSize(3);
    assertThat(found.getFirst().name()).isEqualTo("가운데");
    assertThat(found.getFirst().lat()).isEqualTo(38.005);
    assertThat(found.getFirst().lng()).isEqualTo(130.005);
  }

  @Test
  void usesGistIndexOnGeom() {
    var indexes = jdbc.queryForList("SELECT indexdef FROM pg_indexes WHERE tablename = 'schools'", String.class);
    assertThat(indexes).anySatisfy(def -> assertThat(def).contains("USING gist (geom)"));
  }

  // ---------- 통학구역 ----------
  // 시험 구역: 130.000~130.010 을 경도 130.005 에서 둘로 나눈다. 서쪽은 일반, 동쪽은 공동통학구역(학교 2곳).

  private String insertZoneSchool(String name, double lng, double lat) {
    var id = UUID.randomUUID();
    var sourceId = "T" + id.toString().substring(0, 8);
    jdbc.update("""
        INSERT INTO schools(id, source_school_id, name, level, founding_type, address, geom, source, data_as_of)
        VALUES (?, ?, ?, 'ELEMENTARY', '공립', '시험 주소', ST_SetSRID(ST_MakePoint(?, ?), 4326), ?, DATE '2026-10-01')""",
        id, sourceId, name, lng, lat, SchoolIngestionService.SOURCE_ID);
    return id + "|" + sourceId;
  }

  private void insertZone(String zoneId, boolean shared, double west, double east, String... schoolSourceIds) {
    jdbc.update("""
        INSERT INTO school_zones(zone_id, name, shared, education_office, geom, data_as_of)
        VALUES (?, ?, ?, '시험교육청', ST_Multi(ST_MakeEnvelope(?, 38.000, ?, 38.010, 4326)), DATE '2026-09-20')""",
        zoneId, zoneId + "통학구역", shared, west, east);
    for (var sourceId : schoolSourceIds) {
      jdbc.update("INSERT INTO school_zone_schools(zone_id, source_school_id, school_name) VALUES (?, ?, '시험')", zoneId, sourceId);
    }
  }

  private String insertBuilding(String name, double lng, double lat) {
    var id = UUID.randomUUID();
    jdbc.update("""
        INSERT INTO buildings(id, region_code, canonical_name, location, property_type, geocode_status)
        VALUES (?, (SELECT region_code FROM regions LIMIT 1), ?, ST_SetSRID(ST_MakePoint(?, ?), 4326), 'MULTI', 'OK')""",
        id, name, lng, lat);
    return id.toString();
  }

  @Test
  void findsAssignedSchoolsAndBuildingsBothWays() {
    var west = insertZoneSchool("서쪽초", 130.002, 38.005).split("\\|");
    var eastA = insertZoneSchool("동쪽가초", 130.007, 38.005).split("\\|");
    var eastB = insertZoneSchool("동쪽나초", 130.009, 38.005).split("\\|");
    insertZone("TZ_WEST", false, 130.000, 130.005, west[1]);
    insertZone("TZ_EAST", true, 130.005, 130.010, eastA[1], eastB[1]);
    var inWest = insertBuilding("서쪽빌라", 130.0025, 38.005);
    var nearLine = insertBuilding("경계빌라", 130.0049, 38.005); // 경계에서 약 9m
    var inEast = insertBuilding("동쪽빌라", 130.0080, 38.005);

    var westZone = repository.zoneOfBuilding(inWest, 30).orElseThrow();
    assertThat(westZone.shared()).isFalse();
    assertThat(westZone.nearBoundary()).isFalse();
    assertThat(repository.schoolsOfZone(westZone, inWest)).extracting(s -> s.school().name()).containsExactly("서쪽초");

    assertThat(repository.zoneOfBuilding(nearLine, 30).orElseThrow().nearBoundary()).isTrue();

    var eastZone = repository.zoneOfBuilding(inEast, 30).orElseThrow();
    assertThat(eastZone.shared()).isTrue();
    // 건물에서 가까운 순
    assertThat(repository.schoolsOfZone(eastZone, inEast)).extracting(s -> s.school().name()).containsExactly("동쪽가초", "동쪽나초");

    assertThat(repository.buildingIdsInZones(west[0])).containsOnlyKeys(inWest, nearLine);
    assertThat(repository.buildingIdsInZones(eastB[0])).containsEntry(inEast, true).hasSize(1);
    assertThat(repository.hasZone(west[0])).isTrue();
  }

  @Test
  void buildingOutsideZonesAndSchoolWithoutZone() {
    var school = insertZoneSchool("구역없는초", 130.002, 38.005).split("\\|");
    var building = insertBuilding("바다빌라", 130.050, 38.005);

    assertThat(repository.zoneOfBuilding(building, 30)).isEmpty();
    assertThat(repository.hasZone(school[0])).isFalse();
    assertThat(repository.findElementary(school[0])).isPresent();
    assertThat(repository.findElementary("not-a-uuid")).isEmpty();
  }
}
