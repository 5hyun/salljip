package db.migration;

import com.housinglab.api.loan.LoanRuleCsv;
import java.sql.Date;
import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;

/**
 * 대출 규정 초기값을 draft 로 넣는다(db/seed/loan_rules_seed.csv). 승인 전에는 계산에 쓰이지 않는다.
 * CSV를 고쳐도 이미 적용된 이 마이그레이션은 다시 돌지 않는다. 이후 변경은 관리자 화면(수집·검토)으로 한다.
 */
public class V7__loan_rule_seeds extends BaseJavaMigration {
  @Override
  public void migrate(Context context) throws Exception {
    var rules = LoanRuleCsv.readSeed("draft");
    try (var ps = context.getConnection().prepareStatement("""
        INSERT INTO loan_rules(id, product, item, value_num, value_text, unit, conditions, effective_from, effective_to,
                               source_url, source_published_at, version, status, origin, note)
        VALUES (?, ?, ?, ?, ?, ?, CAST(? AS JSONB), ?, ?, ?, ?, 1, 'draft', 'SEED', ?)
        ON CONFLICT (id) DO NOTHING""")) {
      for (var r : rules) {
        ps.setObject(1, r.id());
        ps.setString(2, r.product().name());
        ps.setString(3, r.item().name());
        ps.setBigDecimal(4, r.valueNum());
        ps.setString(5, r.valueText());
        ps.setString(6, r.unit());
        ps.setString(7, LoanRuleCsv.conditionsToJson(r.conditions()));
        ps.setDate(8, Date.valueOf(r.effectiveFrom()));
        ps.setDate(9, r.effectiveTo() == null ? null : Date.valueOf(r.effectiveTo()));
        ps.setString(10, r.sourceUrl());
        ps.setDate(11, r.sourcePublishedAt() == null ? null : Date.valueOf(r.sourcePublishedAt()));
        ps.setString(12, r.note());
        ps.addBatch();
      }
      ps.executeBatch();
    }
  }
}
