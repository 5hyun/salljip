package com.housinglab.api.market;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class MarketSeriesRepository {
  private final JdbcTemplate jdbc;

  public MarketSeriesRepository(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  public void upsert(MarketSeries s, String period, double value) {
    jdbc.update("""
        INSERT INTO market_series_points(series_code, period, value, unit, source, source_url, fetched_at)
        VALUES (?, ?, ?, ?, '한국은행 경제통계시스템(ECOS)', ?, now())
        ON CONFLICT (series_code, period) DO UPDATE SET value = EXCLUDED.value, fetched_at = now()""",
        s.code(), period, BigDecimal.valueOf(value), s.unit, s.sourceUrl());
  }

  /** period(YYYY-MM) → value, 기간 순. */
  public Map<String, Double> range(MarketSeries s, String from, String to) {
    var out = new LinkedHashMap<String, Double>();
    jdbc.query("SELECT period, value FROM market_series_points WHERE series_code = ? AND period BETWEEN ? AND ? ORDER BY period",
        rs -> { out.put(rs.getString(1), rs.getDouble(2)); }, s.code(), from, to);
    return out;
  }

  public String latestPeriod(MarketSeries s) {
    return jdbc.queryForObject("SELECT MAX(period) FROM market_series_points WHERE series_code = ?", String.class, s.code());
  }
}
