package com.housinglab.api.school;

import static com.housinglab.api.school.SchoolModels.*;

import java.sql.Array;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.stereotype.Repository;

/** schools / school_zones 조회(PostGIS). */
@Repository
public class SchoolRepository {
  private final JdbcTemplate jdbc;

  public SchoolRepository(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  /**
   * 범위 안의 학교를 화면 가운데에서 가까운 순으로 최대 {@code limit}개 돌려준다.
   * (가까운 순은 잘라낼 때 화면 가운데를 남기기 위한 정렬일 뿐, 화면에는 노출하지 않는다.)
   */
  public List<SchoolPin> findInBounds(Bounds bounds, Collection<SchoolLevel> levels, int limit) {
    String[] levelNames = levels.stream().map(Enum::name).toArray(String[]::new);
    double centerLng = (bounds.west() + bounds.east()) / 2;
    double centerLat = (bounds.south() + bounds.north()) / 2;
    return jdbc.query(con -> {
      var ps = con.prepareStatement("""
          SELECT id, name, level, founding_type, address, ST_Y(geom) AS lat, ST_X(geom) AS lng,
                 EXISTS (SELECT 1 FROM school_programs p WHERE p.school_id = schools.id AND p.program_type = 'INNOVATION_FUTURE'
                          AND p.source_url NOT LIKE 'https://example.invalid/%') AS innovation
            FROM schools
           WHERE geom && ST_MakeEnvelope(?, ?, ?, ?, 4326)
             AND level = ANY(?)
           ORDER BY geom <-> ST_SetSRID(ST_MakePoint(?, ?), 4326), id
           LIMIT ?""");
      Array levelArray = con.createArrayOf("varchar", levelNames);
      ps.setDouble(1, bounds.west());
      ps.setDouble(2, bounds.south());
      ps.setDouble(3, bounds.east());
      ps.setDouble(4, bounds.north());
      ps.setArray(5, levelArray);
      ps.setDouble(6, centerLng);
      ps.setDouble(7, centerLat);
      ps.setInt(8, limit);
      return ps;
    }, SchoolRepository::pin);
  }

  /** 학교 위치 데이터의 기준일(가장 최근). 데이터가 없으면 null. */
  public LocalDate dataAsOf() {
    return jdbc.queryForObject("SELECT MAX(data_as_of) FROM schools", LocalDate.class);
  }

  /** 통학구역 데이터의 기준일. 데이터가 없으면 null. */
  public LocalDate zonesDataAsOf() {
    return jdbc.queryForObject("SELECT MAX(data_as_of) FROM school_zones", LocalDate.class);
  }

  public Optional<SchoolPin> findElementary(String schoolId) {
    if (!isUuid(schoolId)) return Optional.empty();
    return jdbc.query("""
        SELECT id, name, level, founding_type, address, ST_Y(geom) AS lat, ST_X(geom) AS lng
          FROM schools WHERE id = ?::uuid AND level = 'ELEMENTARY'""", SchoolRepository::pin, schoolId)
        .stream().findFirst();
  }

  /** 건물 위치가 든 통학구역. 위치가 없거나 어느 구역에도 들지 않으면 비어 있다. */
  public record BuildingZone(String zoneId, String name, boolean shared, boolean nearBoundary) {}

  public Optional<BuildingZone> zoneOfBuilding(String buildingId, double boundaryMeters) {
    if (!isUuid(buildingId)) return Optional.empty();
    return jdbc.query("""
        SELECT z.zone_id, z.name, z.shared,
               ST_DWithin(ST_Boundary(z.geom)::geography, b.location::geography, ?) AS near_boundary
          FROM buildings b
          JOIN school_zones z ON ST_Covers(z.geom, b.location)
         WHERE b.id = ?::uuid AND b.location IS NOT NULL
         LIMIT 1""",
        (rs, i) -> new BuildingZone(rs.getString("zone_id"), rs.getString("name"), rs.getBoolean("shared"), rs.getBoolean("near_boundary")),
        boundaryMeters, buildingId).stream().findFirst();
  }

  /** 통학구역에 연결된 초등학교. 건물에서 가까운 순(직선거리). */
  public List<AssignedSchool> schoolsOfZone(BuildingZone zone, String buildingId) {
    return jdbc.query("""
        SELECT s.id, s.name, s.level, s.founding_type, s.address, ST_Y(s.geom) AS lat, ST_X(s.geom) AS lng,
               ROUND(ST_Distance(s.geom::geography, b.location::geography)) AS distance
          FROM school_zone_schools zs
          JOIN schools s ON s.source = ? AND s.source_school_id = zs.source_school_id AND s.level = 'ELEMENTARY'
          JOIN buildings b ON b.id = ?::uuid
         WHERE zs.zone_id = ?
         ORDER BY distance, s.name""",
        (rs, i) -> new AssignedSchool(pin(rs, i), zone.name(), zone.shared(), rs.getInt("distance")),
        SchoolIngestionService.SOURCE_ID, buildingId, zone.zoneId());
  }

  /** 학교의 통학구역(공동통학구역 포함) 안에 있는 건물 id. 값은 공동통학구역 여부. */
  public Map<String, Boolean> buildingIdsInZones(String schoolId) {
    var result = new LinkedHashMap<String, Boolean>();
    if (!isUuid(schoolId)) return result;
    jdbc.query("""
        SELECT b.id, z.shared
          FROM schools s
          JOIN school_zone_schools zs ON zs.source_school_id = s.source_school_id
          JOIN school_zones z ON z.zone_id = zs.zone_id
          JOIN buildings b ON b.location IS NOT NULL AND ST_Covers(z.geom, b.location)
         WHERE s.id = ?::uuid AND s.source = ?""",
        (RowCallbackHandler) rs -> result.put(rs.getString("id"), rs.getBoolean("shared")),
        schoolId, SchoolIngestionService.SOURCE_ID);
    return result;
  }

  /** 학교가 통학구역 데이터에 연결돼 있는지(사립·국립은 통학구역이 없다). */
  public boolean hasZone(String schoolId) {
    if (!isUuid(schoolId)) return false;
    Boolean found = jdbc.queryForObject("""
        SELECT EXISTS (SELECT 1 FROM schools s JOIN school_zone_schools zs ON zs.source_school_id = s.source_school_id
                        WHERE s.id = ?::uuid AND s.source = ?)""", Boolean.class, schoolId, SchoolIngestionService.SOURCE_ID);
    return Boolean.TRUE.equals(found);
  }

  private static SchoolPin pin(ResultSet rs, int row) throws SQLException {
    return new SchoolPin(
        rs.getString("id"), rs.getString("name"), rs.getString("level"), rs.getString("founding_type"),
        rs.getString("address"), rs.getDouble("lat"), rs.getDouble("lng"), hasColumn(rs, "innovation") && rs.getBoolean("innovation"));
  }

  private static boolean hasColumn(ResultSet rs, String name) throws SQLException {
    var meta = rs.getMetaData();
    for (int i = 1; i <= meta.getColumnCount(); i++) if (name.equalsIgnoreCase(meta.getColumnLabel(i))) return true;
    return false;
  }

  private static boolean isUuid(String value) {
    try {
      UUID.fromString(value);
      return true;
    } catch (IllegalArgumentException | NullPointerException e) {
      return false;
    }
  }
}
