package com.housinglab.api.loan;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/**
 * 대출 규정 검토(승인·반려·내림), 영향 미리보기, 출처 수집 상태, 알림.
 * 모든 요청은 X-Admin-Token 이 ADMIN_TOKEN 과 같아야 한다. 승인은 사람만 한다(자동 승인 경로 없음).
 */
@RestController
@RequestMapping("/api/admin/loan")
public class AdminLoanController {
  static final String TOKEN_HEADER = "X-Admin-Token";
  private final LoanRuleRepository rules;
  private final LoanSourceRepository sources;
  private final LoanSourceCollector collector;
  private final LlmRuleExtractor llm;
  private final LoanAlertNotifier notifier;
  private final byte[] adminToken;

  public AdminLoanController(LoanRuleRepository rules, LoanSourceRepository sources, LoanSourceCollector collector, LlmRuleExtractor llm,
      LoanAlertNotifier notifier, @Value("${housing-lab.admin-token:}") String adminToken) {
    this.rules = rules;
    this.sources = sources;
    this.collector = collector;
    this.llm = llm;
    this.notifier = notifier;
    this.adminToken = adminToken.trim().getBytes(StandardCharsets.UTF_8);
  }

  public record Overview(
      String rulesetVersionId, int drafts, int approved, int openAlerts, boolean scheduledCollect, boolean llmEnabled, String llmModel,
      boolean webhookEnabled, List<LoanSourceRepository.Source> sources, List<LoanSourceRepository.Alert> alerts) {}

  public record RuleDetail(LoanRuleRepository.RuleRow row, List<LoanRule> currentApproved, String snapshotExcerpt, String snapshotDiff) {}

  public record ReviewRequest(String reviewer, String note) {}

  public record PreviewRequest(List<UUID> draftIds) {}

  public record PreviewCell(String scenario, String status, Long limitKrw, java.math.BigDecimal ratePercent) {}

  public record PreviewPersona(String key, String label, List<PreviewCell> before, List<PreviewCell> after, List<String> changed) {}

  public record Preview(String baseVersionId, int draftCount, List<PreviewPersona> personas) {}

  @GetMapping
  Overview overview(@RequestHeader(value = TOKEN_HEADER, required = false) String token) {
    authorize(token);
    var version = rules.latestVersion();
    var openAlerts = sources.alerts(true, 100);
    return new Overview(version.map(v -> String.valueOf(v.id())).orElse("0"), rules.countDrafts(),
        version.map(v -> v.ruleIds().size()).orElse(0), openAlerts.size(), collector.scheduledEnabled(), llm.enabled(), llm.model(),
        notifier.webhookEnabled(), sources.sources(), openAlerts);
  }

  @GetMapping("/rules")
  List<LoanRuleRepository.RuleRow> list(@RequestHeader(value = TOKEN_HEADER, required = false) String token,
      @RequestParam(defaultValue = "draft") String status, @RequestParam(required = false) String product,
      @RequestParam(defaultValue = "500") int limit) {
    authorize(token);
    return rules.list(status.equals("all") ? null : status, product, Math.min(Math.max(limit, 1), 1000));
  }

  @GetMapping("/rules/{id}")
  RuleDetail detail(@RequestHeader(value = TOKEN_HEADER, required = false) String token, @PathVariable UUID id) {
    authorize(token);
    var row = rules.find(id).orElseThrow(() -> new IllegalArgumentException("규정을 찾을 수 없습니다."));
    String excerpt = null;
    String diff = null;
    if (row.snapshotId() != null) {
      var snap = sources.snapshot(row.snapshotId()).orElse(null);
      if (snap != null) {
        diff = snap.diff();
        excerpt = excerpt(snap.body(), row.evidenceQuote());
      }
    }
    return new RuleDetail(row, rules.approvedSameKey(row.rule()), excerpt, diff);
  }

  @PostMapping("/rules/{id}/approve")
  Map<String, Object> approve(@RequestHeader(value = TOKEN_HEADER, required = false) String token, @PathVariable UUID id,
      @RequestBody(required = false) ReviewRequest body) {
    authorize(token);
    long version = rules.approve(id, reviewer(body), body == null ? null : body.note());
    return Map.of("rulesetVersionId", String.valueOf(version));
  }

  public record BatchReview(List<UUID> ids, String reviewer, String note) {}

  @PostMapping("/rules/approve-batch")
  Map<String, Object> approveBatch(@RequestHeader(value = TOKEN_HEADER, required = false) String token, @RequestBody BatchReview body) {
    authorize(token);
    if (body == null || body.ids() == null || body.ids().isEmpty()) throw new IllegalArgumentException("승인할 규정을 골라 주세요.");
    if (body.ids().size() > 300) throw new IllegalArgumentException("한 번에 300개까지 승인할 수 있습니다.");
    long version = rules.approveAll(body.ids(), reviewer(new ReviewRequest(body.reviewer(), body.note())), body.note());
    return Map.of("rulesetVersionId", String.valueOf(version), "approved", body.ids().size());
  }

  @PostMapping("/rules/{id}/reject")
  Map<String, Object> reject(@RequestHeader(value = TOKEN_HEADER, required = false) String token, @PathVariable UUID id,
      @RequestBody(required = false) ReviewRequest body) {
    authorize(token);
    if (body == null || body.note() == null || body.note().isBlank()) throw new IllegalArgumentException("반려 사유를 적어 주세요.");
    rules.reject(id, reviewer(body), body.note());
    return Map.of("ok", true);
  }

  @PostMapping("/rules/{id}/retire")
  Map<String, Object> retire(@RequestHeader(value = TOKEN_HEADER, required = false) String token, @PathVariable UUID id,
      @RequestBody(required = false) ReviewRequest body) {
    authorize(token);
    if (body == null || body.note() == null || body.note().isBlank()) throw new IllegalArgumentException("내리는 사유를 적어 주세요.");
    long version = rules.retire(id, reviewer(body), body.note());
    return Map.of("rulesetVersionId", String.valueOf(version));
  }

  /** 지금 승인된 규정 vs (승인 규정 + 고른 draft)로 표준 가구를 계산해 달라지는 곳을 보여 준다. 아무것도 저장하지 않는다. */
  @PostMapping("/preview")
  Preview preview(@RequestHeader(value = TOKEN_HEADER, required = false) String token, @RequestBody PreviewRequest body) {
    authorize(token);
    if (body == null || body.draftIds() == null || body.draftIds().isEmpty()) throw new IllegalArgumentException("미리 볼 규정을 골라 주세요.");
    if (body.draftIds().size() > 300) throw new IllegalArgumentException("한 번에 300개까지 미리 볼 수 있습니다.");
    var version = rules.latestVersion();
    var base = version.map(rules::ruleSet).orElse(LoanRuleRepository.empty());
    var drafts = new ArrayList<LoanRule>();
    for (var id : body.draftIds()) {
      var row = rules.find(id).orElseThrow(() -> new IllegalArgumentException("규정을 찾을 수 없습니다: " + id));
      if (!"draft".equals(row.rule().status())) throw new IllegalArgumentException("draft 만 미리 볼 수 있습니다: " + id);
      drafts.add(row.rule());
    }
    return new Preview(base.versionId(), drafts.size(), preview(base, drafts, LocalDate.now(LoanService.SEOUL)));
  }

  static List<PreviewPersona> preview(RuleSet base, List<LoanRule> drafts, LocalDate asOf) {
    // 승인 시와 같게: 시행일이 같은 같은 키 승인 규정은 draft 로 갈아 끼운다
    var replaced = new HashSet<String>();
    for (var d : drafts) replaced.add(key(d));
    var merged = new ArrayList<LoanRule>();
    for (var r : base.rules()) if (!replaced.contains(key(r))) merged.add(r);
    merged.addAll(drafts);
    var candidate = new RuleSet("preview", "preview", merged);
    var out = new ArrayList<PreviewPersona>();
    for (var p : LoanPersonas.ALL) {
      var before = cells(new LoanEstimator(base, asOf).estimate(p.request(), 0, null));
      var after = cells(new LoanEstimator(candidate, asOf).estimate(p.request(), 0, null));
      var changed = new ArrayList<String>();
      for (int i = 0; i < before.size(); i++) if (!Objects.equals(before.get(i), after.get(i))) changed.add(before.get(i).scenario());
      out.add(new PreviewPersona(p.key(), p.label(), before, after, changed));
    }
    return out;
  }

  static String key(LoanRule r) {
    return r.product() + "|" + r.item() + "|" + LoanRuleCsv.conditionsToJson(r.conditions()) + "|" + r.effectiveFrom();
  }

  static List<PreviewCell> cells(LoanModels.EstimateResponse response) {
    return response.scenarios().stream()
        .map(s -> new PreviewCell(s.key(), s.status(), s.limit() == null ? null : s.limit().amountKrw(),
            s.rate() == null ? null : s.rate().appliedPercent()))
        .toList();
  }

  @PostMapping("/sources/{id}/collect")
  LoanSourceCollector.Outcome collect(@RequestHeader(value = TOKEN_HEADER, required = false) String token, @PathVariable String id) {
    authorize(token);
    return collector.collectOne(id);
  }

  @PostMapping("/sources/collect-due")
  List<LoanSourceCollector.Outcome> collectDue(@RequestHeader(value = TOKEN_HEADER, required = false) String token) {
    authorize(token);
    return collector.collectDue();
  }

  @GetMapping("/sources/{id}/snapshots")
  List<LoanSourceRepository.Snapshot> snapshots(@RequestHeader(value = TOKEN_HEADER, required = false) String token, @PathVariable String id) {
    authorize(token);
    return sources.snapshots(id, 20);
  }

  @GetMapping("/alerts")
  List<LoanSourceRepository.Alert> alerts(@RequestHeader(value = TOKEN_HEADER, required = false) String token,
      @RequestParam(defaultValue = "true") boolean openOnly) {
    authorize(token);
    return sources.alerts(openOnly, 200);
  }

  @PostMapping("/alerts/{id}/resolve")
  Map<String, Object> resolve(@RequestHeader(value = TOKEN_HEADER, required = false) String token, @PathVariable long id) {
    authorize(token);
    return Map.of("ok", sources.resolveAlert(id));
  }

  static String excerpt(String body, String quote) {
    if (body == null) return null;
    if (quote != null) {
      String q = quote.trim();
      int at = body.indexOf(q.length() > 30 ? q.substring(0, 30) : q);
      if (at >= 0) return body.substring(Math.max(0, at - 400), Math.min(body.length(), at + q.length() + 400));
    }
    return body.substring(0, Math.min(body.length(), 1200));
  }

  static String reviewer(ReviewRequest body) {
    String name = body == null || body.reviewer() == null || body.reviewer().isBlank() ? "admin" : body.reviewer().trim();
    return name.length() > 60 ? name.substring(0, 60) : name;
  }

  private void authorize(String token) {
    if (adminToken.length == 0) {
      throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "ADMIN_TOKEN이 설정되지 않아 관리자 기능을 쓸 수 없습니다.");
    }
    if (token == null || !MessageDigest.isEqual(adminToken, token.trim().getBytes(StandardCharsets.UTF_8))) {
      throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "관리자 토큰이 올바르지 않습니다.");
    }
  }
}
