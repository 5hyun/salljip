package com.housinglab.api.loan;

import com.housinglab.api.usage.ApiProvider;
import com.housinglab.api.usage.ApiUsageRecorder;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 출처 수집 → 해시 비교 → (API) 숫자 그대로 draft / (페이지) 변경 알림 + 선택적 LLM 후보 추출 → 알림.
 * 어떤 경로든 결과는 draft 이고, 승인은 관리자 화면에서 사람만 한다.
 */
@Component
public class LoanSourceCollector {
  private static final Logger log = LoggerFactory.getLogger(LoanSourceCollector.class);
  static final int MAX_BODY_CHARS = 400_000;
  static final int KEEP_SNAPSHOTS = 30;
  static final Pattern META_CHARSET = Pattern.compile("(?i)<meta[^>]+charset=[\"']?([a-z0-9_-]+)");

  private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10))
      .followRedirects(HttpClient.Redirect.NORMAL).build();
  private final LoanSourceRepository sources;
  private final LoanRuleRepository rules;
  private final LlmRuleExtractor llm;
  private final LoanAlertNotifier notifier;
  private final ApiUsageRecorder usage;
  private final boolean scheduled;
  private final com.housinglab.api.common.AppRole appRole;
  private final String userAgent;
  private final String dataGoKrKey;
  private final String finlifeKey;

  public record Outcome(String sourceId, String status, boolean changed, int newDrafts, int rejected, String message) {}

  public LoanSourceCollector(LoanSourceRepository sources, LoanRuleRepository rules, LlmRuleExtractor llm, LoanAlertNotifier notifier,
      ApiUsageRecorder usage,
      com.housinglab.api.common.AppRole appRole,
      @Value("${housing-lab.loan.collect.enabled:false}") boolean scheduled,
      @Value("${housing-lab.loan.user-agent:salljip-loan-monitor/1.0}") String userAgent,
      @Value("${housing-lab.data-go-kr.api-key:}") String dataGoKrKey,
      @Value("${housing-lab.loan.finlife-api-key:}") String finlifeKey) {
    this.sources = sources;
    this.rules = rules;
    this.llm = llm;
    this.notifier = notifier;
    this.usage = usage;
    this.scheduled = scheduled;
    this.appRole = appRole;
    this.userAgent = userAgent;
    this.dataGoKrKey = dataGoKrKey.trim();
    this.finlifeKey = finlifeKey.trim();
  }

  public boolean scheduledEnabled() { return scheduled; }

  @Scheduled(cron = "${housing-lab.loan.collect.cron:0 15 * * * *}", zone = "Asia/Seoul")
  void scheduledRun() {
    if (!scheduled || !appRole.runsJobs()) return;
    collectDue();
  }

  public synchronized List<Outcome> collectDue() {
    var out = new ArrayList<Outcome>();
    var now = Instant.now();
    for (var source : sources.sources()) {
      if (source.due(now)) out.add(collect(source));
    }
    periodicChecks();
    notifier.flush();
    return out;
  }

  public synchronized Outcome collectOne(String id) {
    var source = sources.source(id).orElseThrow(() -> new IllegalArgumentException("출처를 찾을 수 없습니다: " + id));
    var outcome = collect(source);
    notifier.flush();
    return outcome;
  }

  Outcome collect(LoanSourceRepository.Source source) {
    try {
      if (source.kind().equals("NEWS")) return skip(source, "SKIPPED", "뉴스 신호는 1단계에서 쓰지 않습니다(키 없음).");
      String url = requestUrl(source);
      if (url == null) {
        sources.markAttempt(source.id(), false, false, "API 키가 없습니다");
        sources.openAlert("MISSING_KEY", source.id(), source.name() + " 수집에 필요한 API 키가 .env 에 없어요. " + source.termsNote());
        return new Outcome(source.id(), "MISSING_KEY", false, 0, 0, "API 키 없음");
      }
      if (source.kind().equals("PAGE") && !robotsAllowed(source)) {
        sources.markAttempt(source.id(), false, false, "robots.txt 가 수집을 막습니다");
        sources.openAlert("ROBOTS_BLOCKED", source.id(), source.url() + " 경로를 robots.txt 가 막고 있어 수집하지 않아요. 수동 확인으로 바꿔 주세요.");
        return new Outcome(source.id(), "ROBOTS_BLOCKED", false, 0, 0, "robots.txt 차단");
      }
      var response = fetch(url, source);
      int status = response.statusCode();
      if (status / 100 != 2) throw new IllegalStateException("HTTP " + status);
      String raw = decode(response);
      String text = source.kind().equals("PAGE") ? PageText.fromHtml(raw) : raw;
      if (text.length() > MAX_BODY_CHARS) text = text.substring(0, MAX_BODY_CHARS);

      var previous = sources.latestSnapshot(source.id());
      String hash = PageText.sha256(text);
      boolean changed = previous.isEmpty() || !previous.get().contentHash().equals(hash);
      String diff = source.kind().equals("PAGE") && previous.isPresent() && changed ? PageText.diff(previous.get().body(), text, 200) : null;
      long snapshotId = sources.insertSnapshot(source.id(), status, hash, text, diff, changed);

      if (source.expectMarker() != null && !source.expectMarker().isBlank()) {
        if (!text.contains(source.expectMarker())) {
          sources.openAlert("STRUCTURE_CHANGED", source.id(),
              "'" + source.expectMarker() + "' 문구가 페이지에서 사라졌어요. 주소나 페이지 구조가 바뀌었는지 확인해 주세요.");
        } else {
          sources.resolveAlerts("STRUCTURE_CHANGED", source.id());
        }
      }

      int created = 0;
      int rejected = 0;
      if (source.kind().equals("API") && changed) {
        var root = LoanRuleRepository.JSON.readTree(raw);
        var drafts = switch (source.parser()) {
          case "HF_ULOAN_RATE" -> SourceParsers.hfUloanRates(root);
          case "HF_DIDIMDOL_RATE" -> SourceParsers.hfDidimdolRates(root);
          default -> SourceParsers.fssMortgageRates(root);
        };
        for (var draft : drafts) {
          boolean same = rules.approvedSameKey(draft).stream().anyMatch(a -> equalValue(a, draft));
          if (!same && rules.insertDraft(draft, "API", null, snapshotId)) created++;
        }
      } else if (source.kind().equals("PAGE") && changed && source.id().equals("HF_RATE_PAGE")) {
        // 금리 표는 정해진 규칙으로 읽어 draft 로만 넣는다(사람 승인 대기열).
        try {
          for (var draft : SourceParsers.hfRateTable(text)) {
            boolean same = rules.approvedSameKey(draft).stream().anyMatch(a -> equalValue(a, draft));
            if (!same && rules.insertDraft(draft, "SCRAPE", null, snapshotId)) created++;
          }
          sources.resolveAlerts("STRUCTURE_CHANGED", source.id());
        } catch (IllegalArgumentException e) {
          sources.openAlert("STRUCTURE_CHANGED", source.id(), "보금자리론 금리 표를 읽지 못했어요: " + e.getMessage() + " 값은 넣지 않았어요.");
        }
      }
      if (source.kind().equals("PAGE") && changed && previous.isPresent()) {
        String head = diff == null ? "" : diff.lines().limit(15).reduce((a, b) -> a + "\n" + b).orElse("");
        sources.openAlert("SOURCE_CHANGED", source.id(), source.name() + " 내용이 바뀌었어요.\n" + head);
        if (llm.enabled() && RuleExtraction.relevant(diff)) {
          var candidates = llm.extract(source.name(), diff, text);
          var result = RuleExtraction.validate(candidates, text, source.url(), LocalDate.now(LoanService.SEOUL));
          for (var a : result.accepted()) if (rules.insertDraft(a.rule(), "LLM", a.evidenceQuote(), snapshotId)) created++;
          rejected = result.rejected().size();
          if (rejected > 0) {
            sources.openAlert("EXTRACTION_REJECTED", source.id(),
                "자동 추출 후보 " + rejected + "건이 검증에서 탈락했어요(근거 문장·값 불일치 등). 원문을 직접 확인해 주세요.\n"
                    + String.join("\n", result.rejected().subList(0, Math.min(5, rejected))));
          }
        }
      }
      if (created > 0) {
        sources.openAlert("NEW_DRAFTS", null, "검토할 규정 후보가 새로 생겼어요(" + source.name() + " " + created + "건).");
      }
      sources.markAttempt(source.id(), true, changed, null);
      sources.resolveAlerts("FETCH_FAILED", source.id());
      sources.resolveAlerts("MISSING_KEY", source.id());
      sources.pruneSnapshots(source.id(), KEEP_SNAPSHOTS);
      if (source.kind().equals("API")) usage.success(provider(source));
      return new Outcome(source.id(), "OK", changed, created, rejected, changed ? "변경 있음" : "변경 없음");
    } catch (Exception e) {
      String message = safe(e.getMessage());
      log.warn("대출 규정 출처 수집 실패 {}: {}", source.id(), message);
      sources.markAttempt(source.id(), false, false, message);
      if (source.kind().equals("API")) usage.failure(provider(source));
      if (source.consecutiveFailures() + 1 >= 3) {
        sources.openAlert("FETCH_FAILED", source.id(), source.name() + " 수집이 " + (source.consecutiveFailures() + 1) + "번 연속 실패했어요: " + message);
      }
      return new Outcome(source.id(), "FAILED", false, 0, 0, message);
    }
  }

  /** 주기 점검: 스크립트로 채워지는 금리표 월 1회 수동 확인, 곧 끝나는 승인 규정. */
  void periodicChecks() {
    for (var source : sources.sources()) {
      if (source.enabled() && source.id().startsWith("NHUF_") && !sources.recentAlert("MANUAL_CHECK_DUE", source.id(), 30)) {
        sources.openAlert("MANUAL_CHECK_DUE", source.id(),
            source.name() + " 금리표는 화면에서 스크립트로 그려져 자동 수집이 안 돼요. 이번 달 금리를 직접 확인해 주세요: " + source.url());
      }
    }
    var today = LocalDate.now(LoanService.SEOUL);
    var expiring = rules.approvedExpiring(today, today.plusDays(14));
    if (!expiring.isEmpty()) {
      var names = expiring.stream().map(r -> r.product() + "." + r.item() + "(" + r.effectiveTo() + " 종료)").distinct().limit(10).toList();
      sources.openAlert("RULE_EXPIRING", null, "2주 안에 시행이 끝나는 승인 규정이 있어요. 이어질 규정을 확인해 주세요: " + String.join(", ", names));
    }
  }

  // ---------------------------------------------------------------- HTTP

  String requestUrl(LoanSourceRepository.Source source) {
    return switch (source.parser()) {
      case "HF_DIDIMDOL_RATE" -> dataGoKrKey.isEmpty() ? null
          : source.url() + "?serviceKey=" + URLEncoder.encode(dataGoKrKey, StandardCharsets.UTF_8) + "&pageNo=1&numOfRows=100&dataType=JSON";
      case "HF_ULOAN_RATE" -> dataGoKrKey.isEmpty() ? null
          : source.url() + "?serviceKey=" + URLEncoder.encode(dataGoKrKey, StandardCharsets.UTF_8) + "&pageNo=1&numOfRows=100&dataType=JSON";
      case "FSS_MORTGAGE" -> finlifeKey.isEmpty() ? null
          : source.url() + "?auth=" + URLEncoder.encode(finlifeKey, StandardCharsets.UTF_8) + "&topFinGrpNo=020000&pageNo=1";
      default -> source.url();
    };
  }

  HttpResponse<byte[]> fetch(String url, LoanSourceRepository.Source source) throws Exception {
    var request = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(20))
        .header("User-Agent", userAgent).header("Accept-Language", "ko-KR,ko;q=0.9").GET().build();
    return http.send(request, HttpResponse.BodyHandlers.ofByteArray());
  }

  boolean robotsAllowed(LoanSourceRepository.Source source) {
    if (source.robotsCheckedAt() != null && source.robotsAllowed() != null
        && source.robotsCheckedAt().isAfter(Instant.now().minus(Duration.ofHours(24)))) return source.robotsAllowed();
    var uri = URI.create(source.url());
    RobotsPolicy policy;
    try {
      var robotsUrl = uri.getScheme() + "://" + uri.getAuthority() + "/robots.txt";
      var response = http.send(HttpRequest.newBuilder(URI.create(robotsUrl)).timeout(Duration.ofSeconds(10)).header("User-Agent", userAgent).GET().build(),
          HttpResponse.BodyHandlers.ofString());
      if (response.statusCode() / 100 == 2) policy = RobotsPolicy.parse(response.body(), userAgent);
      else if (response.statusCode() / 100 == 4) policy = RobotsPolicy.allowAll(); // RFC 9309: 4xx 는 제한 없음
      else policy = RobotsPolicy.disallowAll();
    } catch (Exception e) {
      policy = RobotsPolicy.disallowAll();
    }
    boolean allowed = policy.allowed(uri.getRawPath() + (uri.getRawQuery() == null ? "" : "?" + uri.getRawQuery()));
    sources.markRobots(source.id(), allowed);
    return allowed;
  }

  static String decode(HttpResponse<byte[]> response) {
    byte[] bytes = response.body();
    Charset charset = StandardCharsets.UTF_8;
    var type = response.headers().firstValue("Content-Type").orElse("");
    var m = Pattern.compile("(?i)charset=([a-z0-9_-]+)").matcher(type);
    String name = m.find() ? m.group(1) : null;
    if (name == null) {
      var head = new String(bytes, 0, Math.min(bytes.length, 4096), StandardCharsets.ISO_8859_1);
      var mm = META_CHARSET.matcher(head);
      if (mm.find()) name = mm.group(1);
    }
    try {
      if (name != null) charset = Charset.forName(name);
    } catch (Exception ignored) {
      // 모르는 이름이면 UTF-8
    }
    return new String(bytes, charset);
  }

  static boolean equalValue(LoanRule a, LoanRule b) {
    boolean num = a.valueNum() == null ? b.valueNum() == null : b.valueNum() != null && a.valueNum().compareTo(b.valueNum()) == 0;
    return num && java.util.Objects.equals(a.valueText(), b.valueText());
  }

  static ApiProvider provider(LoanSourceRepository.Source source) {
    return switch (source.parser()) {
      case "FSS_MORTGAGE" -> ApiProvider.FINLIFE;
      case "HF_DIDIMDOL_RATE" -> ApiProvider.HF_DIDIMDOL_RATE;
      default -> ApiProvider.HF_ULOAN_RATE;
    };
  }

  Outcome skip(LoanSourceRepository.Source source, String status, String message) {
    return new Outcome(source.id(), status, false, 0, 0, message);
  }

  /** 오류 메시지에 키가 섞여 나가지 않게 가린다. */
  String safe(String message) {
    if (message == null) return "알 수 없는 오류";
    String m = message;
    for (String key : List.of(dataGoKrKey, finlifeKey)) {
      if (!key.isEmpty()) m = m.replace(key, "***").replace(URLEncoder.encode(key, StandardCharsets.UTF_8), "***");
    }
    return m;
  }
}
