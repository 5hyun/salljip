package com.housinglab.api.loan;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDate;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;
import org.springframework.transaction.support.DefaultTransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 실제 PostgreSQL(V6·V7 적용)에서 시드·승인·버전·저장 계산 재현을 확인한다. 모든 변경은 마지막에 롤백한다.
 * POSTGIS_TEST_URL=jdbc:postgresql://localhost:15432/housing_lab ./gradlew test --tests '*LoanRepositoryPostgisTest'
 */
@EnabledIfEnvironmentVariable(named = "POSTGIS_TEST_URL", matches = ".+")
class LoanRepositoryPostgisTest {
  private SingleConnectionDataSource ds;
  private LoanRuleRepository repo;
  private JdbcTemplate jdbc;

  /** 리포지토리 안의 트랜잭션이 커밋하지 않게, 바깥 연결 트랜잭션 하나로 묶는다. */
  static final class NoopTx extends AbstractPlatformTransactionManager {
    @Override protected Object doGetTransaction() { return new Object(); }
    @Override protected void doBegin(Object t, TransactionDefinition d) {}
    @Override protected void doCommit(DefaultTransactionStatus s) {}
    @Override protected void doRollback(DefaultTransactionStatus s) {}
  }

  @BeforeEach
  void setUp() throws Exception {
    var base = new DriverManagerDataSource(System.getenv("POSTGIS_TEST_URL"),
        System.getenv().getOrDefault("POSTGIS_TEST_USER", "housing_lab"), System.getenv().getOrDefault("POSTGIS_TEST_PASSWORD", "housing_lab"));
    ds = new SingleConnectionDataSource(base.getConnection(), true);
    ds.getConnection().setAutoCommit(false);
    jdbc = new JdbcTemplate(ds);
    repo = new LoanRuleRepository(jdbc, new TransactionTemplate(new NoopTx()));
  }

  @AfterEach
  void tearDown() throws Exception {
    ds.getConnection().rollback();
    ds.destroy();
  }

  @Test
  void seedsAreLoadedAsDraftsWithStableIds() {
    var seed = LoanRuleCsv.readSeed("draft");
    Integer seeded = jdbc.queryForObject("SELECT COUNT(*) FROM loan_rules WHERE origin = 'SEED'", Integer.class);
    assertThat(seeded).isEqualTo(seed.size());
    var first = repo.find(seed.getFirst().id()).orElseThrow();
    assertThat(first.rule().conditions()).isEqualTo(seed.getFirst().conditions());
    assertThat(first.rule().valueNum()).isEqualByComparingTo(seed.getFirst().valueNum());
  }

  @Test
  void approvingCreatesVersionAndRunsReproduce() {
    jdbc.update("UPDATE loan_rules SET status = 'approved' WHERE origin = 'SEED' AND status = 'draft' AND item <> 'REGULATED_AREA'");
    var someDraft = jdbc.queryForObject("SELECT id FROM loan_rules WHERE status = 'draft' LIMIT 1", UUID.class);
    long v1 = repo.approve(someDraft, "tester", "시험 승인");
    var version = repo.version(v1).orElseThrow();
    var rules = repo.ruleSet(version);
    assertThat(rules.rules()).isNotEmpty().allSatisfy(r -> assertThat(r.status()).isEqualTo("approved"));

    var request = new LoanEstimatorGoldenTest.Req().build();
    var asOf = LocalDate.parse("2026-11-24");
    var result = new LoanEstimator(rules, asOf).estimate(request, 0, "run");
    var runId = UUID.randomUUID();
    repo.saveRun(runId, v1, LoanEstimator.ENGINE_VERSION, asOf,
        LoanRuleRepository.JSON.writeValueAsString(request), LoanRuleRepository.JSON.writeValueAsString(result), 90);

    // 규정 하나를 더 승인해 버전을 올려도, 저장한 계산은 저장 당시 버전으로 같은 결과가 나온다
    var another = jdbc.queryForObject("SELECT id FROM loan_rules WHERE status = 'draft' LIMIT 1", UUID.class);
    long v2 = repo.approve(another, "tester", "두 번째");
    assertThat(v2).isGreaterThan(v1);
    var run = repo.findRun(runId).orElseThrow();
    var again = new LoanEstimator(repo.ruleSet(repo.version(run.versionId()).orElseThrow()), run.asOf())
        .estimate(LoanRuleRepository.JSON.readValue(run.requestJson(), LoanModels.EstimateRequest.class), 0, "run");
    assertThat(LoanRuleRepository.JSON.readTree(LoanRuleRepository.JSON.writeValueAsString(again)))
        .isEqualTo(LoanRuleRepository.JSON.readTree(run.responseJson()));
  }

  @Test
  void onlyDraftsCanBeApprovedOrRejected() {
    var id = jdbc.queryForObject("SELECT id FROM loan_rules WHERE status = 'draft' LIMIT 1", UUID.class);
    repo.reject(id, "tester", "근거 부족");
    assertThatThrownBy(() -> repo.approve(id, "tester", "")).isInstanceOf(IllegalArgumentException.class);
    assertThat(repo.find(id).orElseThrow().rule().status()).isEqualTo("rejected");
  }
}
