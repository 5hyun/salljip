package com.housinglab.api.complex;

import static com.housinglab.api.complex.ComplexModels.*;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class ComplexRepository {
  static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");
  private final JdbcTemplate jdbc;

  public ComplexRepository(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  public Optional<ComplexInfo> info(UUID id) {
    return jdbc.query("""
        SELECT b.id, b.region_code, r.name AS region_name, b.canonical_name,
               r.name || ' ' || COALESCE(b.road_address, CONCAT_WS(' ', b.umd_name, b.jibun)) AS address,
               b.umd_name, ST_X(b.location) AS lon, ST_Y(b.location) AS lat, b.built_year, b.property_type
          FROM buildings b JOIN regions r ON r.region_code = b.region_code WHERE b.id = ?""",
        (rs, i) -> new ComplexInfo(rs.getString("id"), rs.getString("region_code"), rs.getString("region_name"),
            rs.getString("canonical_name"), rs.getString("address"), rs.getString("umd_name"),
            rs.getObject("lon", Double.class), rs.getObject("lat", Double.class), rs.getObject("built_year", Integer.class),
            rs.getString("property_type")), id).stream().findFirst();
  }

  public List<AreaType> areas(UUID id) {
    return jdbc.query("""
        SELECT exclusive_area_m2 AS area,
               COUNT(*) FILTER (WHERE trade_type = 'SALE') AS sale,
               COUNT(*) FILTER (WHERE trade_type = 'JEONSE') AS jeonse,
               COUNT(*) FILTER (WHERE trade_type = 'MONTHLY') AS monthly,
               MAX(contract_date) AS last_date
          FROM trades WHERE building_id = ? AND canceled_at IS NULL
         GROUP BY exclusive_area_m2 ORDER BY exclusive_area_m2""",
        (rs, i) -> new AreaType(rs.getBigDecimal("area"), pyeong(rs.getBigDecimal("area")), rs.getInt("sale"), rs.getInt("jeonse"),
            rs.getInt("monthly"), rs.getObject("last_date", LocalDate.class)), id);
  }

  public int[] counts(UUID id) {
    return jdbc.queryForObject("""
        SELECT COUNT(*) FILTER (WHERE trade_type = 'SALE'), COUNT(*) FILTER (WHERE trade_type = 'JEONSE'),
               COUNT(*) FILTER (WHERE trade_type = 'MONTHLY')
          FROM trades WHERE building_id = ? AND canceled_at IS NULL""",
        (rs, i) -> new int[] {rs.getInt(1), rs.getInt(2), rs.getInt(3)}, id);
  }

  public Optional<TradeRow> latest(UUID id, String type) {
    return jdbc.query(SELECT_TRADE + " WHERE t.building_id = ? AND t.trade_type = ? AND t.canceled_at IS NULL ORDER BY t.contract_date DESC, t.id LIMIT 1",
        ComplexRepository::trade, id, type).stream().findFirst();
  }

  /** 같은 면적의 기간 내 가격들(취소 제외). */
  public List<Long> prices(UUID id, String type, BigDecimal area, LocalDate from) {
    return jdbc.queryForList("""
        SELECT price_krw FROM trades
         WHERE building_id = ? AND trade_type = ? AND exclusive_area_m2 = ? AND canceled_at IS NULL AND contract_date >= ?""",
        Long.class, id, type, area, from);
  }

  public Optional<long[]> maxPrice(UUID id, String type, BigDecimal area) {
    return jdbc.query("""
        SELECT price_krw, contract_date FROM trades
         WHERE building_id = ? AND trade_type = ? AND exclusive_area_m2 = ? AND canceled_at IS NULL
         ORDER BY price_krw DESC, contract_date DESC LIMIT 1""",
        (rs, i) -> new long[] {rs.getLong(1), rs.getObject(2, LocalDate.class).toEpochDay()}, id, type, area).stream().findFirst();
  }

  public record TradeQuery(UUID id, String type, List<BigDecimal> areas, LocalDate from, String sort, int page, int size, boolean includeCanceled) {}

  public int countTrades(TradeQuery q) {
    var args = new ArrayList<Object>();
    String where = where(q, args);
    Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM trades t" + where, Integer.class, args.toArray());
    return n == null ? 0 : n;
  }

  public List<TradeRow> trades(TradeQuery q) {
    var args = new ArrayList<Object>();
    String where = where(q, args);
    String order = "price".equals(q.sort()) ? " ORDER BY t.price_krw DESC, t.contract_date DESC, t.id" : " ORDER BY t.contract_date DESC, t.id";
    args.add(q.size());
    args.add(q.page() * q.size());
    return jdbc.query(SELECT_TRADE + where + order + " LIMIT ? OFFSET ?", ComplexRepository::trade, args.toArray());
  }

  public List<SeriesPoint> series(UUID id, String type, List<BigDecimal> areas, LocalDate from) {
    var args = new ArrayList<Object>();
    String where = where(new TradeQuery(id, type, areas, from, "recent", 0, 0, false), args);
    return jdbc.query("SELECT t.contract_date, t.price_krw, t.exclusive_area_m2, t.floor FROM trades t" + where + " ORDER BY t.contract_date",
        (rs, i) -> new SeriesPoint(rs.getObject(1, LocalDate.class), rs.getLong(2), rs.getBigDecimal(3), rs.getObject(4, Integer.class)),
        args.toArray());
  }

  public String dataAsOf() {
    Timestamp ts = jdbc.queryForObject("SELECT MAX(data_as_of) FROM trades", Timestamp.class);
    return ts == null ? null : ts.toInstant().atZone(SEOUL).toLocalDate().toString();
  }

  private static String where(TradeQuery q, List<Object> args) {
    var sql = new StringBuilder(" WHERE t.building_id = ? AND t.trade_type = ?");
    args.add(q.id());
    args.add(q.type());
    if (!q.includeCanceled()) sql.append(" AND t.canceled_at IS NULL");
    if (q.from() != null) {
      sql.append(" AND t.contract_date >= ?");
      args.add(q.from());
    }
    if (q.areas() != null && !q.areas().isEmpty()) {
      sql.append(" AND t.exclusive_area_m2 = ANY (?)");
      args.add(q.areas().toArray(BigDecimal[]::new));
    }
    return sql.toString();
  }

  static final String SELECT_TRADE = """
      SELECT t.id, t.contract_date, t.exclusive_area_m2, t.floor, t.price_krw, t.monthly_rent_krw, t.trade_type,
             t.canceled_at, t.deal_kind, t.registered_on, t.contract_kind
        FROM trades t""";

  static TradeRow trade(ResultSet rs, int i) throws SQLException {
    Timestamp canceled = rs.getTimestamp("canceled_at");
    return new TradeRow(rs.getString("id"), rs.getObject("contract_date", LocalDate.class), rs.getBigDecimal("exclusive_area_m2"),
        pyeong(rs.getBigDecimal("exclusive_area_m2")), rs.getObject("floor", Integer.class), rs.getLong("price_krw"),
        rs.getLong("monthly_rent_krw"), rs.getString("trade_type"), canceled != null,
        canceled == null ? null : canceled.toInstant().atZone(SEOUL).toLocalDate(), rs.getString("deal_kind"),
        rs.getObject("registered_on", LocalDate.class), rs.getString("contract_kind"));
  }

  // ---------------------------------------------------------------- 검색

  public List<SearchComplex> searchComplexes(String q, int limit) {
    return jdbc.query("""
        SELECT b.id, b.canonical_name, b.umd_name, r.name AS region_name, b.built_year, s.price_krw, s.contract_date
          FROM buildings b JOIN regions r ON r.region_code = b.region_code
          LEFT JOIN LATERAL (SELECT price_krw, contract_date FROM trades t
                              WHERE t.building_id = b.id AND t.trade_type = 'SALE' AND t.canceled_at IS NULL
                              ORDER BY contract_date DESC LIMIT 1) s ON TRUE
         WHERE b.location IS NOT NULL AND (b.canonical_name ILIKE ? OR b.canonical_name % ?)
         ORDER BY (b.canonical_name ILIKE ?) DESC, similarity(b.canonical_name, ?) DESC, b.canonical_name
         LIMIT ?""",
        (rs, i) -> new SearchComplex(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4), rs.getObject(5, Integer.class),
            rs.getObject(6, Long.class), rs.getObject(7, LocalDate.class)),
        "%" + q + "%", q, q + "%", q, limit);
  }

  public List<SearchPlace> searchPlaces(String q, int limit) {
    return jdbc.query("""
        SELECT b.umd_name, b.region_code, r.name, AVG(ST_X(b.location)), AVG(ST_Y(b.location)), COUNT(*)
          FROM buildings b JOIN regions r ON r.region_code = b.region_code
         WHERE b.location IS NOT NULL AND b.umd_name ILIKE ?
         GROUP BY b.umd_name, b.region_code, r.name ORDER BY COUNT(*) DESC LIMIT ?""",
        (rs, i) -> new SearchPlace(rs.getString(1), rs.getString(2), rs.getString(3), rs.getDouble(4), rs.getDouble(5), rs.getInt(6)),
        "%" + q + "%", limit);
  }

  public List<SearchSchool> searchSchools(String q, int limit) {
    return jdbc.query("""
        SELECT id::text, name, level, address FROM schools WHERE name ILIKE ? ORDER BY name LIMIT ?""",
        (rs, i) -> new SearchSchool(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4)), "%" + q + "%", limit);
  }
}
