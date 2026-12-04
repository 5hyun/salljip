package com.housinglab.api.loan;

import static com.housinglab.api.loan.LoanModels.*;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

@Service
@EnableScheduling
public class LoanService {
  static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");
  private final LoanRuleRepository repository;
  private final int keepDays;
  @org.springframework.beans.factory.annotation.Autowired(required = false)
  private com.housinglab.api.common.AppRole appRole;

  public LoanService(LoanRuleRepository repository, @Value("${housing-lab.loan.run-keep-days:90}") int keepDays) {
    this.repository = repository;
    this.keepDays = keepDays;
  }

  public record GuideRule(
      String id, String product, String item, java.math.BigDecimal valueNum, String valueText, String unit,
      java.util.Map<String, String> conditions, LocalDate effectiveFrom, LocalDate effectiveTo,
      String sourceUrl, LocalDate sourcePublishedAt, String note) {}

  public record GuideRules(String rulesetVersionId, LocalDate asOfDate, List<GuideRule> current, List<GuideRule> upcoming, int pendingRuleDrafts) {}

  public record RunResult(EstimateResponse stored, boolean reproduced, String rulesetVersionId, LocalDate asOfDate) {}

  public EstimateResponse estimate(EstimateRequest req) {
    var asOf = req.asOfDate() == null ? LocalDate.now(SEOUL) : req.asOfDate();
    var version = req.rulesetVersionId() == null || req.rulesetVersionId().isBlank()
        ? repository.latestVersion()
        : repository.version(parseVersion(req.rulesetVersionId()));
    if (req.rulesetVersionId() != null && !req.rulesetVersionId().isBlank() && version.isEmpty()) {
      throw new IllegalArgumentException("규정 버전을 찾을 수 없습니다: " + req.rulesetVersionId());
    }
    var rules = version.map(repository::ruleSet).orElse(LoanRuleRepository.empty());
    boolean save = req.save() && version.isPresent();
    var runId = save ? UUID.randomUUID() : null;
    var response = new LoanEstimator(rules, asOf).estimate(req, repository.countDrafts(), runId == null ? null : runId.toString());
    if (save) {
      repository.saveRun(runId, version.get().id(), LoanEstimator.ENGINE_VERSION, asOf,
          LoanRuleRepository.JSON.writeValueAsString(withoutSave(req)), LoanRuleRepository.JSON.writeValueAsString(response), keepDays);
    }
    return response;
  }

  /** 저장된 계산을 같은 규정 버전·기준일로 다시 계산해 그대로 나오는지 확인한다. */
  public RunResult run(UUID id) {
    var row = repository.findRun(id).orElseThrow(() -> new IllegalArgumentException("저장된 계산이 없거나 보관 기간이 지났습니다."));
    var stored = LoanRuleRepository.JSON.readValue(row.responseJson(), EstimateResponse.class);
    var request = LoanRuleRepository.JSON.readValue(row.requestJson(), EstimateRequest.class);
    var version = repository.version(row.versionId()).orElseThrow();
    var again = new LoanEstimator(repository.ruleSet(version), row.asOf()).estimate(request, stored.pendingRuleDrafts(), stored.runId());
    // jsonb 는 키 순서·공백을 바꾸므로 문자열이 아니라 JSON 트리로 비교한다.
    boolean same = Objects.equals(LoanRuleRepository.JSON.readTree(row.responseJson()),
        LoanRuleRepository.JSON.readTree(LoanRuleRepository.JSON.writeValueAsString(again)));
    return new RunResult(stored, same, String.valueOf(row.versionId()), row.asOf());
  }

  public GuideRules rules(LocalDate asOfOrNull) {
    var asOf = asOfOrNull == null ? LocalDate.now(SEOUL) : asOfOrNull;
    var version = repository.latestVersion();
    var rules = version.map(repository::ruleSet).orElse(LoanRuleRepository.empty());
    var current = rules.rules().stream().filter(r -> r.effectiveOn(asOf)).map(LoanService::guide).toList();
    var upcoming = rules.rules().stream().filter(r -> r.effectiveFrom().isAfter(asOf)).map(LoanService::guide).toList();
    return new GuideRules(rules.versionId(), asOf, current, upcoming, repository.countDrafts());
  }

  @Scheduled(cron = "0 30 4 * * *", zone = "Asia/Seoul")
  void purgeExpiredRuns() {
    if (appRole != null && !appRole.runsJobs()) return;
    repository.purgeExpiredRuns();
  }

  static GuideRule guide(LoanRule r) {
    return new GuideRule(r.id().toString(), r.product().name(), r.item().name(), r.valueNum(), r.valueText(), r.unit(),
        r.conditions(), r.effectiveFrom(), r.effectiveTo(), r.sourceUrl(), r.sourcePublishedAt(), r.note());
  }

  static EstimateRequest withoutSave(EstimateRequest r) {
    return new EstimateRequest(r.house(), r.cashKrw(), r.income(), r.household(), r.existingLoans(), r.maturityYears(),
        r.repayment(), r.bankRateAssumptionPercent(), r.asOfDate(), r.rulesetVersionId(), false);
  }

  static long parseVersion(String value) {
    try {
      return Long.parseLong(value.trim());
    } catch (NumberFormatException e) {
      throw new IllegalArgumentException("규정 버전은 숫자여야 합니다.");
    }
  }
}
