package com.housinglab.api.catalog;

import static com.housinglab.api.catalog.CatalogModels.*;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * 실거래가 수집기(ingestion 패키지)가 PostGIS에 적재한 국토교통부 매매 실거래를 읽는다.
 * 지도에 올릴 수 있도록 좌표가 확보된 건물만 반환한다. 전월세는 아직 수집하지 않는다.
 */
@Component
public class JdbcCatalog {
  private static final String BUILDING_SQL = """
      SELECT b.id, b.region_code, b.property_type, b.canonical_name,
             r.name || ' ' || COALESCE(b.road_address, CONCAT_WS(' ', b.umd_name, b.jibun)) AS address,
             ST_X(b.location) AS lon, ST_Y(b.location) AS lat, b.built_year
        FROM buildings b JOIN regions r ON r.region_code = b.region_code
       WHERE b.location IS NOT NULL""";
  private static final String TRADE_COLUMNS =
      "t.id, t.building_id, t.contract_date, t.exclusive_area_m2, t.price_krw, t.floor, t.canceled_at, t.source_fingerprint, t.trade_type, t.monthly_rent_krw";

  private final JdbcTemplate jdbc;

  public JdbcCatalog(JdbcTemplate jdbc) { this.jdbc = jdbc; }

  /** 건물별 최신·직전 매매와 조건에 맞는 거래 수. */
  public record BuildingSales(Trade latest, Trade previous, int count) {}

  /** 시·군·구 목록. 상위명은 이름의 첫 단어(예: 서울특별시)다. */
  public List<Region> regions() {
    return jdbc.query("SELECT region_code, name FROM regions ORDER BY region_code", (rs, i) -> {
      String name = rs.getString("name");
      int space = name.indexOf(' ');
      return new Region(rs.getString("region_code"), name, space < 0 ? name : name.substring(0, space));
    });
  }

  public List<Building> buildings(Collection<String> regionCodes) {
    if (regionCodes == null || regionCodes.isEmpty()) return jdbc.query(BUILDING_SQL, JdbcCatalog::building);
    return jdbc.query(BUILDING_SQL + " AND b.region_code = ANY (?)", JdbcCatalog::building, (Object) textArray(regionCodes));
  }

  /** id로 건물을 찾는다. 좌표가 없는 건물과 잘못된 id는 빠진다. */
  public List<Building> buildingsByIds(Collection<String> ids) {
    var valid = ids.stream().filter(JdbcCatalog::isDatabaseId).toList();
    if (valid.isEmpty()) return List.of();
    return jdbc.query(BUILDING_SQL + " AND b.id = ANY (?::uuid[])", JdbcCatalog::building, (Object) textArray(valid));
  }

  /** {@code from} 이후 계약된, 해제되지 않은 유사면적 매매. */
  public List<Trade> sales(Collection<String> regionCodes, LocalDate from, BigDecimal areaMin, BigDecimal areaMax) {
    return jdbc.query("SELECT " + TRADE_COLUMNS + """
         FROM trades t
        WHERE t.region_code = ANY (?) AND t.contract_date >= ? AND t.canceled_at IS NULL AND t.trade_type = 'SALE'
          AND t.exclusive_area_m2 BETWEEN ? AND ? AND t.building_id IS NOT NULL""",
        JdbcCatalog::trade, textArray(regionCodes), from, areaMin, areaMax);
  }

  public Map<String, BuildingSales> latestSales(
      String regionCode, BigDecimal areaMin, BigDecimal areaMax, long priceMin, long priceMax) {
    return latestTrades(regionCode, "SALE", areaMin, areaMax, priceMin, priceMax);
  }

  /** 거래 유형(SALE·JEONSE·MONTHLY)별 건물마다 최신·직전 거래. 전월세의 가격은 보증금. */
  public Map<String, BuildingSales> latestTrades(
      String regionCode, String tradeType, BigDecimal areaMin, BigDecimal areaMax, long priceMin, long priceMax) {
    // 지역 전체 거래를 윈도 함수로 정렬하면 수십만 건을 디스크 정렬하게 되어 느리다.
    // 건물별 개수는 GROUP BY로 세고, 최신 2건은 idx_trades_building_date로 건물마다 바로 꺼낸다.
    var rows = jdbc.query("""
        SELECT g.cnt, %s
          FROM (SELECT building_id, COUNT(*) AS cnt
                  FROM trades
                 WHERE region_code = ? AND trade_type = ? AND canceled_at IS NULL AND building_id IS NOT NULL
                   AND exclusive_area_m2 BETWEEN ? AND ? AND price_krw BETWEEN ? AND ?
                 GROUP BY building_id) g
         CROSS JOIN LATERAL (
                SELECT * FROM trades t
                 WHERE t.building_id = g.building_id AND t.trade_type = ? AND t.canceled_at IS NULL
                   AND t.exclusive_area_m2 BETWEEN ? AND ? AND t.price_krw BETWEEN ? AND ?
                 ORDER BY t.contract_date DESC, t.id
                 LIMIT 2) t
         ORDER BY g.building_id, t.contract_date DESC, t.id""".formatted(TRADE_COLUMNS),
        (rs, i) -> new Object[] {trade(rs, i), rs.getInt("cnt")},
        regionCode, tradeType, areaMin, areaMax, priceMin, priceMax, tradeType, areaMin, areaMax, priceMin, priceMax);
    var grouped = new HashMap<String, List<Object[]>>();
    rows.forEach(row -> grouped.computeIfAbsent(((Trade) row[0]).buildingId(), key -> new ArrayList<>()).add(row));
    var result = new HashMap<String, BuildingSales>();
    grouped.forEach((buildingId, list) -> result.put(buildingId, new BuildingSales(
        (Trade) list.get(0)[0], list.size() > 1 ? (Trade) list.get(1)[0] : null, (int) list.get(0)[1])));
    return result;
  }

  public List<Trade> tradesForBuilding(String buildingId, LocalDate from, LocalDate to, BigDecimal areaMin) {
    return jdbc.query("SELECT " + TRADE_COLUMNS + """
         FROM trades t
        WHERE t.building_id = ? AND t.canceled_at IS NULL AND t.trade_type = 'SALE'
          AND (CAST(? AS DATE) IS NULL OR t.contract_date >= ?)
          AND (CAST(? AS DATE) IS NULL OR t.contract_date <= ?)
          AND (CAST(? AS NUMERIC) IS NULL OR t.exclusive_area_m2 >= ?)
        ORDER BY t.contract_date DESC""",
        JdbcCatalog::trade, UUID.fromString(buildingId), from, from, to, to, areaMin, areaMin);
  }

  public Instant dataAsOf() {
    Timestamp asOf = jdbc.queryForObject("SELECT MAX(data_as_of) FROM trades", Timestamp.class);
    return asOf == null ? Instant.EPOCH : asOf.toInstant();
  }

  public List<Map<String, String>> sources() {
    return jdbc.query("""
        SELECT source_id, dataset, permission, attribution FROM source_licenses
         WHERE source_id LIKE 'MOLIT\\_%' ORDER BY source_id""",
        (rs, i) -> Map.of("id", rs.getString(1), "name", rs.getString(2), "status", rs.getString(3), "attribution", rs.getString(4)));
  }

  public static boolean isDatabaseId(String buildingId) {
    try {
      UUID.fromString(buildingId);
      return true;
    } catch (IllegalArgumentException e) {
      return false;
    }
  }

  /** pgjdbc는 String[]을 text[]로 바인딩한다. */
  private static String[] textArray(Collection<String> values) { return values.toArray(String[]::new); }

  private static Building building(ResultSet rs, int row) throws SQLException {
    Integer builtYear = rs.getObject("built_year", Integer.class);
    return new Building(
        rs.getString("id"), rs.getString("region_code"), rs.getString("canonical_name"), rs.getString("address"),
        rs.getDouble("lon"), rs.getDouble("lat"), 0, builtYear == null ? 0 : builtYear, rs.getString("property_type"));
  }

  private static Trade trade(ResultSet rs, int row) throws SQLException {
    String fingerprint = rs.getString("source_fingerprint");
    int colon = fingerprint.indexOf(':');
    return new Trade(
        rs.getString("id"), rs.getString("building_id"), rs.getObject("contract_date", LocalDate.class),
        rs.getBigDecimal("exclusive_area_m2"), rs.getLong("price_krw"), rs.getLong("monthly_rent_krw"), rs.getInt("floor"), rs.getString("trade_type"),
        rs.getTimestamp("canceled_at") != null, colon < 0 ? "MOLIT" : fingerprint.substring(0, colon));
  }
}
