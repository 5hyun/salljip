package com.housinglab.api.ingestion;

import com.housinglab.api.common.AppRole;
import com.housinglab.api.config.JsonCache;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.locks.ReentrantLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * worker 역할의 매일 수집. 최근 3개월을 다시 받아 늦은 신고·해제를 반영하고,
 * 좌표가 없는 건물을 지오코딩한 뒤 "수집 완료" 이벤트를 남기고 조회 캐시를 비운다.
 * 외부 API 가 실패해도 기존 데이터는 그대로 두고(마지막 정상값 유지) 다음 날 다시 시도한다.
 */
@Component
public class IngestionScheduler {
  private static final Logger log = LoggerFactory.getLogger(IngestionScheduler.class);
  static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");

  private final TradeIngestionService trades;
  private final GeocodingService geocoding;
  private final JsonCache cache;
  private final JdbcTemplate jdbc;
  private final AppRole role;
  private final boolean enabled;
  private final List<String> regions;
  private final ReentrantLock lock = new ReentrantLock();

  public IngestionScheduler(TradeIngestionService trades, GeocodingService geocoding, JsonCache cache, JdbcTemplate jdbc, AppRole role,
      @Value("${housing-lab.ingest.daily-enabled:true}") boolean enabled,
      @Value("${housing-lab.ingest.daily-regions:11350}") String regions) {
    this.trades = trades;
    this.geocoding = geocoding;
    this.cache = cache;
    this.jdbc = jdbc;
    this.role = role;
    this.enabled = enabled;
    this.regions = Arrays.stream(regions.split(",")).map(String::trim).filter(s -> !s.isEmpty()).toList();
  }

  @Scheduled(cron = "${housing-lab.ingest.daily-cron:0 30 5 * * *}", zone = "Asia/Seoul")
  void daily() {
    if (!enabled || !role.runsJobs()) return;
    runOnce();
  }

  /** @return 새로 들어온 거래 수(실패해도 예외를 던지지 않는다). */
  public int runOnce() {
    if (!lock.tryLock()) {
      log.info("이전 수집이 아직 도는 중이라 건너뜀");
      return 0;
    }
    try {
      int inserted = 0;
      var end = YearMonth.now(SEOUL);
      for (String region : regions) {
        for (var type : List.of(PropertyType.APT, PropertyType.APT_RENT)) {
          try {
            for (var s : trades.ingest(region, end.minusMonths(3), end, List.of(type), 3)) {
              inserted += s.inserted();
              log.info("[매일 수집] {} {} 신규 {} / 갱신 {}{}", region, s.type(), s.inserted(), s.updated(),
                  s.error() == null ? "" : " / 오류: " + s.error());
            }
          } catch (RuntimeException e) {
            log.warn("[매일 수집] {} {} 실패: {}", region, type, e.getMessage());
          }
        }
        try {
          geocoding.geocodePending(region);
        } catch (RuntimeException e) {
          log.warn("[매일 수집] {} 지오코딩 실패: {}", region, e.getMessage());
        }
      }
      jdbc.update("INSERT INTO outbox_events(kind, payload) VALUES ('TRADES_INGESTED', CAST(? AS JSONB))",
          "{\"inserted\":" + inserted + ",\"regions\":\"" + String.join(",", regions) + "\"}");
      cache.clearTradeCaches();
      jdbc.update("UPDATE outbox_events SET processed_at = now() WHERE kind = 'TRADES_INGESTED' AND processed_at IS NULL");
      return inserted;
    } finally {
      lock.unlock();
    }
  }
}
