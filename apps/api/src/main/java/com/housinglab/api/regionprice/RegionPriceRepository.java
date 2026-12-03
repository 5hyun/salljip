package com.housinglab.api.regionprice;

import static com.housinglab.api.regionprice.RegionPriceModels.*;

import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class RegionPriceRepository {
  private final JdbcTemplate jdbc;

  public RegionPriceRepository(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  /** 값이 비어 있는 칸은 기존 값을 지우지 않는다. */
  public void upsert(Region region, MonthValue value) {
    jdbc.update("""
        INSERT INTO region_price_stats(region_code, stat_month, median_krw, mean_krw, source, fetched_at)
        VALUES (?, ?, ?, ?, ?, now())
        ON CONFLICT (region_code, stat_month) DO UPDATE SET
          median_krw = COALESCE(EXCLUDED.median_krw, region_price_stats.median_krw),
          mean_krw = COALESCE(EXCLUDED.mean_krw, region_price_stats.mean_krw),
          source = EXCLUDED.source,
          fetched_at = now()""",
        region.name(), value.month(), value.medianKrw(), value.meanKrw(), SOURCE);
  }

  /** 최근 두 달(최신 먼저). */
  public List<MonthValue> latest(Region region, int limit) {
    return jdbc.query("""
        SELECT stat_month, median_krw, mean_krw FROM region_price_stats
         WHERE region_code = ? ORDER BY stat_month DESC LIMIT ?""",
        (rs, i) -> new MonthValue(rs.getString(1), rs.getObject(2, Long.class), rs.getObject(3, Long.class)), region.name(), limit);
  }

  public boolean isEmpty() {
    Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM region_price_stats", Integer.class);
    return n == null || n == 0;
  }
}
