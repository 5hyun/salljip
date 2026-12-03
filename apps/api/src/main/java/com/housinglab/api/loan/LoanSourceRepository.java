package com.housinglab.api.loan;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** loan_sources / loan_source_snapshots / loan_alerts. */
@Repository
public class LoanSourceRepository {
  private final JdbcTemplate jdbc;

  public LoanSourceRepository(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  public record Source(
      String id, String name, int tier, String kind, String url, int intervalHours, String parser, String expectMarker,
      boolean enabled, String termsNote, Boolean robotsAllowed, Instant robotsCheckedAt, Instant lastAttemptAt,
      Instant lastSuccessAt, Instant lastChangedAt, String lastError, int consecutiveFailures) {

    public boolean due(Instant now) {
      return enabled && (lastAttemptAt == null || lastAttemptAt.plusSeconds(intervalHours * 3600L).isBefore(now));
    }
  }

  public record Snapshot(long id, String sourceId, Instant fetchedAt, Integer httpStatus, String contentHash, String body, String diff, boolean changed) {}

  public record Alert(long id, String kind, String sourceId, String message, Instant createdAt, Instant notifiedAt, Instant resolvedAt) {}

  public List<Source> sources() {
    return jdbc.query("SELECT * FROM loan_sources ORDER BY tier, id", (rs, i) -> source(rs));
  }

  public Optional<Source> source(String id) {
    return jdbc.query("SELECT * FROM loan_sources WHERE id = ?", (rs, i) -> source(rs), id).stream().findFirst();
  }

  public void markRobots(String id, boolean allowed) {
    jdbc.update("UPDATE loan_sources SET robots_allowed = ?, robots_checked_at = now() WHERE id = ?", allowed, id);
  }

  public void markAttempt(String id, boolean success, boolean changed, String error) {
    if (success) {
      jdbc.update("""
          UPDATE loan_sources SET last_attempt_at = now(), last_success_at = now(), last_error = NULL, consecutive_failures = 0,
                 last_changed_at = CASE WHEN ? THEN now() ELSE last_changed_at END
           WHERE id = ?""", changed, id);
    } else {
      jdbc.update("""
          UPDATE loan_sources SET last_attempt_at = now(), last_error = ?, consecutive_failures = consecutive_failures + 1 WHERE id = ?""",
          error == null ? null : error.substring(0, Math.min(error.length(), 500)), id);
    }
  }

  public Optional<Snapshot> latestSnapshot(String sourceId) {
    return jdbc.query("SELECT * FROM loan_source_snapshots WHERE source_id = ? ORDER BY id DESC LIMIT 1", (rs, i) -> snapshot(rs), sourceId)
        .stream().findFirst();
  }

  public Optional<Snapshot> snapshot(long id) {
    return jdbc.query("SELECT * FROM loan_source_snapshots WHERE id = ?", (rs, i) -> snapshot(rs), id).stream().findFirst();
  }

  public List<Snapshot> snapshots(String sourceId, int limit) {
    return jdbc.query("""
        SELECT id, source_id, fetched_at, http_status, content_hash, NULL AS body, diff, changed
          FROM loan_source_snapshots WHERE source_id = ? ORDER BY id DESC LIMIT ?""", (rs, i) -> snapshot(rs), sourceId, limit);
  }

  public long insertSnapshot(String sourceId, Integer httpStatus, String hash, String body, String diff, boolean changed) {
    return jdbc.queryForObject("""
        INSERT INTO loan_source_snapshots(source_id, http_status, content_hash, body, diff, changed)
        VALUES (?, ?, ?, ?, ?, ?) RETURNING id""", Long.class, sourceId, httpStatus, hash, body, diff, changed);
  }

  /** 출처별 최근 keep 개만 남긴다(규정 draft 가 가리키는 스냅샷은 지우지 않는다). */
  public int pruneSnapshots(String sourceId, int keep) {
    return jdbc.update("""
        DELETE FROM loan_source_snapshots s
         WHERE s.source_id = ?
           AND s.id NOT IN (SELECT id FROM loan_source_snapshots WHERE source_id = ? ORDER BY id DESC LIMIT ?)
           AND NOT EXISTS (SELECT 1 FROM loan_rules r WHERE r.snapshot_id = s.id)""", sourceId, sourceId, keep);
  }

  // ---------------------------------------------------------------- 알림

  /** 같은 종류·출처의 풀리지 않은 알림이 있으면 새로 만들지 않는다. @return 새 알림 id, 중복이면 empty */
  public Optional<Long> openAlert(String kind, String sourceId, String message) {
    Integer open = jdbc.queryForObject("""
        SELECT COUNT(*) FROM loan_alerts WHERE kind = ? AND source_id IS NOT DISTINCT FROM ? AND resolved_at IS NULL""",
        Integer.class, kind, sourceId);
    if (open != null && open > 0) return Optional.empty();
    return Optional.ofNullable(jdbc.queryForObject(
        "INSERT INTO loan_alerts(kind, source_id, message) VALUES (?, ?, ?) RETURNING id", Long.class, kind, sourceId, message));
  }

  public boolean recentAlert(String kind, String sourceId, int days) {
    Integer n = jdbc.queryForObject("""
        SELECT COUNT(*) FROM loan_alerts WHERE kind = ? AND source_id IS NOT DISTINCT FROM ? AND created_at > now() - make_interval(days => ?)""",
        Integer.class, kind, sourceId, days);
    return n != null && n > 0;
  }

  public List<Alert> alerts(boolean openOnly, int limit) {
    return jdbc.query("SELECT * FROM loan_alerts" + (openOnly ? " WHERE resolved_at IS NULL" : "") + " ORDER BY id DESC LIMIT ?",
        (rs, i) -> alert(rs), limit);
  }

  public List<Alert> unnotified() {
    return jdbc.query("SELECT * FROM loan_alerts WHERE notified_at IS NULL AND resolved_at IS NULL ORDER BY id", (rs, i) -> alert(rs));
  }

  public void markNotified(long id) {
    jdbc.update("UPDATE loan_alerts SET notified_at = now() WHERE id = ?", id);
  }

  public boolean resolveAlert(long id) {
    return jdbc.update("UPDATE loan_alerts SET resolved_at = now() WHERE id = ? AND resolved_at IS NULL", id) > 0;
  }

  public void resolveAlerts(String kind, String sourceId) {
    jdbc.update("UPDATE loan_alerts SET resolved_at = now() WHERE kind = ? AND source_id IS NOT DISTINCT FROM ? AND resolved_at IS NULL", kind, sourceId);
  }

  // ---------------------------------------------------------------- 매핑

  static Instant ts(ResultSet rs, String col) throws SQLException {
    Timestamp t = rs.getTimestamp(col);
    return t == null ? null : t.toInstant();
  }

  static Source source(ResultSet rs) throws SQLException {
    return new Source(rs.getString("id"), rs.getString("name"), rs.getInt("tier"), rs.getString("kind"), rs.getString("url"),
        rs.getInt("interval_hours"), rs.getString("parser"), rs.getString("expect_marker"), rs.getBoolean("enabled"),
        rs.getString("terms_note"), rs.getObject("robots_allowed", Boolean.class), ts(rs, "robots_checked_at"),
        ts(rs, "last_attempt_at"), ts(rs, "last_success_at"), ts(rs, "last_changed_at"), rs.getString("last_error"),
        rs.getInt("consecutive_failures"));
  }

  static Snapshot snapshot(ResultSet rs) throws SQLException {
    return new Snapshot(rs.getLong("id"), rs.getString("source_id"), ts(rs, "fetched_at"), rs.getObject("http_status", Integer.class),
        rs.getString("content_hash"), rs.getString("body"), rs.getString("diff"), rs.getBoolean("changed"));
  }

  static Alert alert(ResultSet rs) throws SQLException {
    return new Alert(rs.getLong("id"), rs.getString("kind"), rs.getString("source_id"), rs.getString("message"),
        ts(rs, "created_at"), ts(rs, "notified_at"), ts(rs, "resolved_at"));
  }
}
