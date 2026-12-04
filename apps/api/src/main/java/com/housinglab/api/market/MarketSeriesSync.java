package com.housinglab.api.market;

import com.housinglab.api.common.AppRole;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * worker: 매일 07:10 최근 24개월을 다시 받는다(한국은행은 매월 말 전월치를 발표·수정).
 * 처음(자료 없음)에는 2006-01 부터 채운다. 실패하면 이전 값을 그대로 둔다(마지막 정상값 유지).
 */
@Component
public class MarketSeriesSync {
  private static final Logger log = LoggerFactory.getLogger(MarketSeriesSync.class);
  static final DateTimeFormatter YYYYMM = DateTimeFormatter.ofPattern("yyyyMM");
  private final EcosClient client;
  private final MarketSeriesRepository repo;
  private final AppRole role;

  public MarketSeriesSync(EcosClient client, MarketSeriesRepository repo, AppRole role) {
    this.client = client;
    this.repo = repo;
    this.role = role;
  }

  @EventListener(ApplicationReadyEvent.class)
  void warmUp() {
    if (role.runsJobs() && client.configured() && repo.latestPeriod(MarketSeries.KOSPI) == null) {
      Thread.ofVirtual().name("ecos-warmup").start(() -> sync(true));
    }
  }

  @Scheduled(cron = "${housing-lab.ecos.sync-cron:0 10 7 * * *}", zone = "Asia/Seoul")
  void daily() {
    if (role.runsJobs() && client.configured()) sync(false);
  }

  public synchronized int sync(boolean full) {
    var end = YearMonth.now(ZoneId.of("Asia/Seoul"));
    var start = full ? YearMonth.of(2006, 1) : end.minusMonths(24);
    int written = 0;
    for (var s : MarketSeries.values()) {
      try {
        for (var e : client.monthly(s, start.format(YYYYMM), end.format(YYYYMM)).entrySet()) {
          repo.upsert(s, e.getKey(), e.getValue());
          written++;
        }
      } catch (RuntimeException e) {
        log.warn("ECOS {} 수집 실패(이전 값 유지): {}", s, e.getMessage());
      }
    }
    log.info("ECOS 시계열 {}건 갱신", written);
    return written;
  }
}
