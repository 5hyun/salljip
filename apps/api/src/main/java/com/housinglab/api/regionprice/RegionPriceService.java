package com.housinglab.api.regionprice;

import static com.housinglab.api.regionprice.RegionPriceModels.*;

import java.time.YearMonth;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/**
 * 시도별 아파트 시세(중위·평균) 월별 수집.
 * 월간 자료는 다음 달 15일 공표라, 매일 아침 최근 12개월을 다시 받아 덮어쓴다(지역 3곳 × 표 2개 = 하루 6회 호출).
 */
@Service
public class RegionPriceService {
  private static final Logger log = LoggerFactory.getLogger(RegionPriceService.class);
  static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");
  static final DateTimeFormatter YYYYMM = DateTimeFormatter.ofPattern("yyyyMM");

  private final RebStatsClient client;
  private final RegionPriceRepository repository;
  private final boolean enabled;
  private final com.housinglab.api.common.AppRole appRole;

  public RegionPriceService(RebStatsClient client, RegionPriceRepository repository,
      com.housinglab.api.common.AppRole appRole,
      @Value("${housing-lab.reb.sync-enabled:true}") boolean enabled) {
    this.appRole = appRole;
    this.client = client;
    this.repository = repository;
    this.enabled = enabled;
  }

  /** 처음 켤 때 표가 비어 있으면 한 번 받아 둔다(부팅을 막지 않게 별도 스레드). */
  @EventListener(ApplicationReadyEvent.class)
  void warmUp() {
    if (!enabled || !appRole.runsJobs() || !client.configured() || !repository.isEmpty()) return;
    Thread.ofVirtual().name("region-price-warmup").start(this::syncQuietly);
  }

  @Scheduled(cron = "${housing-lab.reb.sync-cron:0 40 6 * * *}", zone = "Asia/Seoul")
  void scheduled() {
    if (enabled && appRole.runsJobs() && client.configured()) syncQuietly();
  }

  void syncQuietly() {
    try {
      int n = sync(12);
      log.info("시도별 아파트 시세 {}건 갱신", n);
    } catch (RuntimeException e) {
      log.warn("시도별 아파트 시세 수집 실패: {}", e.getMessage());
    }
  }

  public synchronized int sync(int months) {
    var end = YearMonth.now(SEOUL);
    var start = end.minusMonths(months);
    int written = 0;
    for (var region : Region.values()) {
      Map<String, Long[]> byMonth = new LinkedHashMap<>();
      for (var row : client.monthly(MEDIAN_TABLE, region.clsId(), start.format(YYYYMM), end.format(YYYYMM))) {
        byMonth.computeIfAbsent(row.month(), k -> new Long[2])[0] = RebStatsParser.toWon(row.value(), row.unit());
      }
      for (var row : client.monthly(MEAN_TABLE, region.clsId(), start.format(YYYYMM), end.format(YYYYMM))) {
        byMonth.computeIfAbsent(row.month(), k -> new Long[2])[1] = RebStatsParser.toWon(row.value(), row.unit());
      }
      for (var e : byMonth.entrySet()) {
        repository.upsert(region, new MonthValue(e.getKey(), e.getValue()[0], e.getValue()[1]));
        written++;
      }
    }
    return written;
  }

  public RegionPriceResponse forRegionCode(String regionCode) {
    Optional<Region> region = Region.fromRegionCode(regionCode);
    if (region.isEmpty()) return new RegionPriceResponse(false, null, "이 지역은 아직 시세를 보여드리지 않아요.");
    var rows = repository.latest(region.get(), 2);
    if (rows.isEmpty()) return new RegionPriceResponse(false, null, "시세 자료를 아직 받아오지 못했어요.");
    var now = rows.get(0);
    var prev = rows.size() > 1 ? rows.get(1) : null;
    return new RegionPriceResponse(true, new RegionPrice(region.get().name(), region.get().label(), display(now.month()), now.medianKrw(), now.meanKrw(),
        prev == null ? null : display(prev.month()), prev == null ? null : prev.medianKrw(), prev == null ? null : prev.meanKrw(),
        SOURCE, SOURCE_URL, NOTE), null);
  }

  static String display(String yyyymm) {
    return yyyymm.substring(0, 4) + "-" + yyyymm.substring(4, 6);
  }
}
