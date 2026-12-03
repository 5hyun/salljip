package com.housinglab.api.loan;

import com.housinglab.api.loan.LoanRule.Item;
import com.housinglab.api.loan.LoanRule.Product;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Array;
import java.sql.Date;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/** loan_rules / loan_ruleset_versions / loan_calculation_runs. */
@Repository
public class LoanRuleRepository {
  static final JsonMapper JSON = JsonMapper.builder().build();
  private final JdbcTemplate jdbc;
  private final TransactionTemplate tx;

  public LoanRuleRepository(JdbcTemplate jdbc, TransactionTemplate tx) {
    this.jdbc = jdbc;
    this.tx = tx;
  }

  public record VersionRow(long id, List<UUID> ruleIds, String hash, Instant createdAt) {}

  /** 관리자 화면용 행(규정 + 검토 정보). */
  public record RuleRow(
      LoanRule rule, String origin, String evidenceQuote, String reviewNote, String reviewedBy, Instant reviewedAt,
      UUID supersedesId, Long snapshotId, Instant createdAt) {}

  // ---------------------------------------------------------------- 버전·규정 조회

  public Optional<VersionRow> latestVersion() {
    return jdbc.query("SELECT id, rule_ids, hash, created_at FROM loan_ruleset_versions ORDER BY id DESC LIMIT 1", (rs, i) -> version(rs, i))
        .stream().findFirst();
  }

  public Optional<VersionRow> version(long id) {
    return jdbc.query("SELECT id, rule_ids, hash, created_at FROM loan_ruleset_versions WHERE id = ?", (rs, i) -> version(rs, i), id)
        .stream().findFirst();
  }

  private VersionRow version(ResultSet rs, int i) throws SQLException {
    var ids = new ArrayList<UUID>();
    for (Object o : (Object[]) rs.getArray("rule_ids").getArray()) ids.add((UUID) o);
    return new VersionRow(rs.getLong("id"), List.copyOf(ids), rs.getString("hash"), rs.getTimestamp("created_at").toInstant());
  }

  /** 버전에 담긴 규정(상태와 무관하게 id로 읽는다 → retired 된 규정도 재현 가능). */
  public RuleSet ruleSet(VersionRow version) {
    if (version.ruleIds().isEmpty()) return new RuleSet(String.valueOf(version.id()), version.hash(), List.of());
    var rules = jdbc.query(con -> {
      var ps = con.prepareStatement(SELECT_RULE + " WHERE id = ANY(?)");
      ps.setArray(1, con.createArrayOf("uuid", version.ruleIds().toArray()));
      return ps;
    }, (rs, i) -> rule(rs));
    return new RuleSet(String.valueOf(version.id()), version.hash(), rules);
  }

  /** 아직 아무것도 승인하지 않았을 때의 빈 규정 묶음. */
  public static RuleSet empty() { return new RuleSet("0", "", List.of()); }

  /** 기간 안에 시행이 끝나는 승인 규정. */
  public List<LoanRule> approvedExpiring(LocalDate from, LocalDate to) {
    return jdbc.query(SELECT_RULE + " WHERE status = 'approved' AND effective_to BETWEEN ? AND ? ORDER BY effective_to",
        (rs, i) -> rule(rs), Date.valueOf(from), Date.valueOf(to));
  }

  public int countDrafts() {
    Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM loan_rules WHERE status = 'draft'", Integer.class);
    return n == null ? 0 : n;
  }

  public List<RuleRow> list(String status, String product, int limit) {
    var sql = new StringBuilder(SELECT_ROW + " WHERE 1 = 1");
    var args = new ArrayList<Object>();
    if (status != null && !status.isBlank()) { sql.append(" AND status = ?"); args.add(status); }
    if (product != null && !product.isBlank()) { sql.append(" AND product = ?"); args.add(product); }
    sql.append(" ORDER BY product, item, effective_from DESC, id LIMIT ?");
    args.add(limit);
    return jdbc.query(sql.toString(), (rs, i) -> row(rs), args.toArray());
  }

  public Optional<RuleRow> find(UUID id) {
    return jdbc.query(SELECT_ROW + " WHERE id = ?", (rs, i) -> row(rs), id).stream().findFirst();
  }

  /** 같은 상품·항목·조건의 현재 승인 규정(비교·diff용). */
  public List<LoanRule> approvedSameKey(LoanRule rule) {
    return jdbc.query(SELECT_RULE + " WHERE status = 'approved' AND product = ? AND item = ? AND conditions = CAST(? AS JSONB)",
        (rs, i) -> rule(rs), rule.product().name(), rule.item().name(), LoanRuleCsv.conditionsToJson(rule.conditions()));
  }

  // ---------------------------------------------------------------- 쓰기

  /** 새 draft. 같은 내용(같은 id)이 이미 있으면 넣지 않는다. @return 새로 넣었으면 true */
  public boolean insertDraft(LoanRule rule, String origin, String evidenceQuote, Long snapshotId) {
    int n = jdbc.update("""
        INSERT INTO loan_rules(id, product, item, value_num, value_text, unit, conditions, effective_from, effective_to,
                               source_url, source_published_at, version, status, origin, evidence_quote, note, snapshot_id)
        VALUES (?, ?, ?, ?, ?, ?, CAST(? AS JSONB), ?, ?, ?, ?, ?, 'draft', ?, ?, ?, ?)
        ON CONFLICT (id) DO NOTHING""",
        rule.id(), rule.product().name(), rule.item().name(), rule.valueNum(), rule.valueText(), rule.unit(),
        LoanRuleCsv.conditionsToJson(rule.conditions()), Date.valueOf(rule.effectiveFrom()),
        rule.effectiveTo() == null ? null : Date.valueOf(rule.effectiveTo()), rule.sourceUrl(),
        rule.sourcePublishedAt() == null ? null : Date.valueOf(rule.sourcePublishedAt()), rule.version(), origin,
        evidenceQuote, rule.note(), snapshotId);
    return n > 0;
  }

  /**
   * 승인: draft → approved. 규정 행은 승인 뒤 고치지 않는다. 시행일이 같은 기존 승인 규정만 내리고(정정),
   * 그 시점의 승인 규정 묶음으로 새 버전을 만든다. @return 새 버전 id
   */
  public long approve(UUID id, String reviewer, String note) {
    return approveAll(List.of(id), reviewer, note);
  }

  /** 여러 draft 를 한 번에 승인하고 버전은 하나만 만든다. 하나라도 draft 가 아니면 전부 취소한다. */
  public long approveAll(List<UUID> ids, String reviewer, String note) {
    if (ids.isEmpty()) throw new IllegalArgumentException("승인할 규정을 골라 주세요.");
    Long versionId = tx.execute(status -> {
      String label = null;
      for (var id : ids) {
        var row = find(id).orElseThrow(() -> new IllegalArgumentException("규정을 찾을 수 없습니다: " + id));
        if (!"draft".equals(row.rule().status())) throw new IllegalArgumentException("draft 상태만 승인할 수 있습니다: " + id);
        var rule = row.rule();
        UUID supersedes = null;
        for (var old : approvedSameKey(rule)) {
          supersedes = old.id();
          // 시행일이 같으면 정정이므로 옛 규정을 내린다. 시행일이 다르면 둘 다 두고 기준일로 골라 쓴다(RuleSet.matching).
          if (old.effectiveFrom().equals(rule.effectiveFrom())) jdbc.update("UPDATE loan_rules SET status = 'retired' WHERE id = ?", old.id());
        }
        jdbc.update("""
            UPDATE loan_rules SET status = 'approved', reviewed_by = ?, reviewed_at = now(), review_note = ?, supersedes_id = COALESCE(?, supersedes_id)
             WHERE id = ?""", reviewer, note, supersedes, id);
        if (label == null) label = rule.product() + "." + rule.item();
      }
      return createVersion(reviewer, "승인 " + ids.size() + "건: " + label + (ids.size() > 1 ? " 외" : ""));
    });
    return versionId == null ? 0 : versionId;
  }

  public void reject(UUID id, String reviewer, String note) {
    int n = jdbc.update("""
        UPDATE loan_rules SET status = 'rejected', reviewed_by = ?, reviewed_at = now(), review_note = ?
         WHERE id = ? AND status = 'draft'""", reviewer, note, id);
    if (n == 0) throw new IllegalArgumentException("draft 상태만 반려할 수 있습니다.");
  }

  /** 승인 규정을 내린다(잘못 승인한 경우). 새 버전을 만든다. */
  public long retire(UUID id, String reviewer, String note) {
    Long versionId = tx.execute(status -> {
      int n = jdbc.update("""
          UPDATE loan_rules SET status = 'retired', reviewed_by = ?, reviewed_at = now(), review_note = ?
           WHERE id = ? AND status = 'approved'""", reviewer, note, id);
      if (n == 0) throw new IllegalArgumentException("승인된 규정만 내릴 수 있습니다.");
      return createVersion(reviewer, "내림: " + id);
    });
    return versionId == null ? 0 : versionId;
  }

  long createVersion(String by, String note) {
    var ids = jdbc.queryForList("SELECT id FROM loan_rules WHERE status = 'approved' ORDER BY id", UUID.class);
    String hash = hash(ids);
    return jdbc.query(con -> {
      var ps = con.prepareStatement("INSERT INTO loan_ruleset_versions(rule_ids, hash, created_by, note) VALUES (?, ?, ?, ?) RETURNING id");
      Array array = con.createArrayOf("uuid", ids.toArray());
      ps.setArray(1, array);
      ps.setString(2, hash);
      ps.setString(3, by);
      ps.setString(4, note);
      return ps;
    }, (rs, i) -> rs.getLong(1)).getFirst();
  }

  static String hash(List<UUID> ids) {
    try {
      var digest = MessageDigest.getInstance("SHA-256");
      for (var id : ids) digest.update(id.toString().getBytes(StandardCharsets.UTF_8));
      return HexFormat.of().formatHex(digest.digest());
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  // ---------------------------------------------------------------- 계산 결과(선택 저장)

  public void saveRun(UUID id, long versionId, String engineVersion, LocalDate asOf, String requestJson, String responseJson, int keepDays) {
    jdbc.update("""
        INSERT INTO loan_calculation_runs(id, expires_at, ruleset_version_id, engine_version, as_of_date, request_json, response_json)
        VALUES (?, ?, ?, ?, ?, CAST(? AS JSONB), CAST(? AS JSONB))""",
        id, Timestamp.from(Instant.now().plusSeconds(keepDays * 86_400L)), versionId, engineVersion, Date.valueOf(asOf), requestJson, responseJson);
  }

  public record RunRow(UUID id, long versionId, String engineVersion, LocalDate asOf, String requestJson, String responseJson, Instant createdAt) {}

  public Optional<RunRow> findRun(UUID id) {
    return jdbc.query("""
        SELECT id, ruleset_version_id, engine_version, as_of_date, request_json::text, response_json::text, created_at
          FROM loan_calculation_runs WHERE id = ? AND expires_at > now()""",
        (rs, i) -> new RunRow(rs.getObject(1, UUID.class), rs.getLong(2), rs.getString(3), rs.getDate(4).toLocalDate(),
            rs.getString(5), rs.getString(6), rs.getTimestamp(7).toInstant()), id).stream().findFirst();
  }

  public int purgeExpiredRuns() {
    return jdbc.update("DELETE FROM loan_calculation_runs WHERE expires_at <= now()");
  }

  // ---------------------------------------------------------------- 매핑

  static final String COLUMNS = """
      id, product, item, value_num, value_text, unit, conditions::text AS conditions, effective_from, effective_to,
      source_url, source_published_at, version, status, note""";
  static final String SELECT_RULE = "SELECT " + COLUMNS + " FROM loan_rules";
  static final String SELECT_ROW = "SELECT " + COLUMNS
      + ", origin, evidence_quote, review_note, reviewed_by, reviewed_at, supersedes_id, snapshot_id, created_at FROM loan_rules";

  static LoanRule rule(ResultSet rs) throws SQLException {
    Map<String, String> conditions = new TreeMap<>(JSON.readValue(rs.getString("conditions"), new TypeReference<LinkedHashMap<String, String>>() {}));
    var to = rs.getDate("effective_to");
    var published = rs.getDate("source_published_at");
    return new LoanRule(rs.getObject("id", UUID.class), Product.valueOf(rs.getString("product")), Item.valueOf(rs.getString("item")),
        rs.getBigDecimal("value_num") == null ? null : rs.getBigDecimal("value_num").stripTrailingZeros(), rs.getString("value_text"),
        rs.getString("unit"), conditions, rs.getDate("effective_from").toLocalDate(), to == null ? null : to.toLocalDate(),
        rs.getString("source_url"), published == null ? null : published.toLocalDate(), rs.getInt("version"),
        rs.getString("status"), rs.getString("note"));
  }

  static RuleRow row(ResultSet rs) throws SQLException {
    var reviewedAt = rs.getTimestamp("reviewed_at");
    return new RuleRow(rule(rs), rs.getString("origin"), rs.getString("evidence_quote"), rs.getString("review_note"),
        rs.getString("reviewed_by"), reviewedAt == null ? null : reviewedAt.toInstant(),
        rs.getObject("supersedes_id", UUID.class), rs.getObject("snapshot_id", Long.class),
        rs.getTimestamp("created_at").toInstant());
  }
}
