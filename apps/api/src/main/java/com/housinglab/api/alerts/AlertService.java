package com.housinglab.api.alerts;

import com.housinglab.api.common.AppRole;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 관심 지역 새 실거래 알림. 앱 안 알림만 만든다(이메일·푸시 없음, 개인 정보 없음).
 * 수집이 끝난 뒤(매일 07:30) 구독마다 마지막 확인 이후 새로 들어온 거래 수를 센다.
 */
@Service
public class AlertService {
  private static final Logger log = LoggerFactory.getLogger(AlertService.class);
  static final int MAX_SUBSCRIPTIONS = 10;
  private final JdbcTemplate jdbc;
  private final AppRole role;

  public AlertService(JdbcTemplate jdbc, AppRole role) {
    this.jdbc = jdbc;
    this.role = role;
  }

  public record Subscription(String id, String regionCode, String regionName, String tradeType, BigDecimal areaMin, BigDecimal areaMax) {}

  public record SubscribeRequest(String regionCode, String tradeType, BigDecimal areaMin, BigDecimal areaMax) {}

  public record Notification(String id, String title, String link, int tradeCount, boolean read, Instant createdAt) {}

  public List<Subscription> subscriptions(String userId) {
    return jdbc.query("""
        SELECT s.id, s.region_code, r.name, s.trade_type, s.area_min, s.area_max FROM alert_subscriptions s
          LEFT JOIN regions r ON r.region_code = s.region_code WHERE s.user_id = ?::uuid ORDER BY s.created_at""",
        (rs, i) -> new Subscription(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4), rs.getBigDecimal(5), rs.getBigDecimal(6)), userId);
  }

  public String subscribe(String userId, SubscribeRequest r) {
    if (r.regionCode() == null || !r.regionCode().matches("\\d{5}")) throw new IllegalArgumentException("시군구를 골라 주세요.");
    if (jdbc.queryForList("SELECT 1 FROM regions WHERE region_code = ?", Integer.class, r.regionCode()).isEmpty()) {
      throw new IllegalArgumentException("아직 데이터가 없는 지역이에요.");
    }
    String type = r.tradeType() == null ? "SALE" : r.tradeType().toUpperCase();
    if (!type.equals("SALE") && !type.equals("JEONSE")) throw new IllegalArgumentException("매매·전세 중에 골라 주세요.");
    if (r.areaMin() != null && r.areaMax() != null && r.areaMin().compareTo(r.areaMax()) > 0) throw new IllegalArgumentException("면적 범위를 확인해 주세요.");
    Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM alert_subscriptions WHERE user_id = ?::uuid", Integer.class, userId);
    if (n != null && n >= MAX_SUBSCRIPTIONS) throw new IllegalArgumentException("관심 지역은 10곳까지예요.");
    var id = UUID.randomUUID();
    jdbc.update("""
        INSERT INTO alert_subscriptions(id, user_id, region_code, trade_type, area_min, area_max) VALUES (?, ?::uuid, ?, ?, ?, ?)
        ON CONFLICT (user_id, region_code, trade_type) DO UPDATE SET area_min = EXCLUDED.area_min, area_max = EXCLUDED.area_max""",
        id, userId, r.regionCode(), type, r.areaMin(), r.areaMax());
    return id.toString();
  }

  public void unsubscribe(String userId, String id) {
    jdbc.update("DELETE FROM alert_subscriptions WHERE user_id = ?::uuid AND id = ?::uuid", userId, UUID.fromString(id));
  }

  public List<Notification> notifications(String userId) {
    return jdbc.query("""
        SELECT id, title, link, trade_count, read_at IS NOT NULL, created_at FROM user_notifications
         WHERE user_id = ?::uuid ORDER BY created_at DESC LIMIT 50""",
        (rs, i) -> new Notification(rs.getString(1), rs.getString(2), rs.getString(3), rs.getInt(4), rs.getBoolean(5), rs.getTimestamp(6).toInstant()), userId);
  }

  public void markRead(String userId) {
    jdbc.update("UPDATE user_notifications SET read_at = now() WHERE user_id = ?::uuid AND read_at IS NULL", userId);
  }

  @Scheduled(cron = "${housing-lab.alerts.cron:0 30 7 * * *}", zone = "Asia/Seoul")
  void scheduled() {
    if (!role.runsJobs()) return;
    try {
      log.info("관심 지역 알림 {}건 생성", run(Instant.now()));
    } catch (RuntimeException e) {
      log.warn("관심 지역 알림 실패: {}", e.getMessage());
    }
  }

  /** @return 만든 알림 수. 같은 구간을 두 번 세지 않게 구독마다 last_checked_at 을 now 로 옮긴다. */
  @Transactional
  public int run(Instant now) {
    int created = 0;
    var subs = jdbc.queryForList("""
        SELECT s.id, s.user_id, s.region_code, r.name, s.trade_type, s.area_min, s.area_max, s.last_checked_at
          FROM alert_subscriptions s JOIN app_users u ON u.id = s.user_id LEFT JOIN regions r ON r.region_code = s.region_code
         WHERE u.alerts_enabled""");
    for (Map<String, Object> s : subs) {
      Integer count = jdbc.queryForObject("""
          SELECT COUNT(*) FROM trades WHERE region_code = ? AND trade_type = ? AND canceled_at IS NULL
             AND data_as_of > ? AND data_as_of <= ?
             AND (?::numeric IS NULL OR exclusive_area_m2 >= ?::numeric) AND (?::numeric IS NULL OR exclusive_area_m2 <= ?::numeric)""",
          Integer.class, s.get("region_code"), s.get("trade_type"), s.get("last_checked_at"), Timestamp.from(now),
          s.get("area_min"), s.get("area_min"), s.get("area_max"), s.get("area_max"));
      if (count != null && count > 0) {
        String region = s.get("name") == null ? (String) s.get("region_code") : (String) s.get("name");
        String type = "JEONSE".equals(s.get("trade_type")) ? "전세" : "매매";
        jdbc.update("INSERT INTO user_notifications(id, user_id, subscription_id, title, link, trade_count) VALUES (?, ?, ?, ?, ?, ?)",
            UUID.randomUUID(), s.get("user_id"), s.get("id"), region + " 새 " + type + " 실거래 " + count + "건",
            "/?region=" + s.get("region_code") + "&type=" + ((String) s.get("trade_type")).toLowerCase(), count);
        created++;
      }
      jdbc.update("UPDATE alert_subscriptions SET last_checked_at = ? WHERE id = ?", Timestamp.from(now), s.get("id"));
    }
    return created;
  }
}
