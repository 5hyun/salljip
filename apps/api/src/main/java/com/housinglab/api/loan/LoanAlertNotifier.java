package com.housinglab.api.loan;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * 알림은 항상 관리자 화면(/admin/loan)에 쌓이고, 웹훅 주소가 있으면 추가로 보낸다.
 * LOAN_ALERT_WEBHOOK_FORMAT=slack(기본) → {"text": …} / telegram → sendMessage(chat_id, text).
 * 개인 입력값은 알림에 담지 않는다(출처·규정 변경 정보만).
 */
@Component
public class LoanAlertNotifier {
  private static final Logger log = LoggerFactory.getLogger(LoanAlertNotifier.class);
  private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
  private final LoanSourceRepository sources;
  private final String url;
  private final String format;
  private final String telegramChatId;
  private final String adminUrl;

  public LoanAlertNotifier(LoanSourceRepository sources,
      @Value("${housing-lab.loan.alert-webhook-url:}") String url,
      @Value("${housing-lab.loan.alert-webhook-format:slack}") String format,
      @Value("${housing-lab.loan.alert-telegram-chat-id:}") String telegramChatId,
      @Value("${housing-lab.loan.admin-url:http://localhost:3000/admin/loan}") String adminUrl) {
    this.sources = sources;
    this.url = url.trim();
    this.format = format.trim().toLowerCase(java.util.Locale.ROOT);
    this.telegramChatId = telegramChatId.trim();
    this.adminUrl = adminUrl;
  }

  public boolean webhookEnabled() { return !url.isEmpty(); }

  /** 아직 안 보낸 알림을 보낸다. 웹훅이 없으면 화면 알림만 남기고 보낸 것으로 표시하지 않는다. */
  public int flush() {
    if (!webhookEnabled()) return 0;
    int sent = 0;
    for (var alert : sources.unnotified()) {
      String text = "[우리 살 집 · 대출 규정] " + label(alert.kind()) + (alert.sourceId() == null ? "" : " · " + alert.sourceId())
          + "\n" + alert.message() + "\n검토: " + adminUrl;
      if (send(text)) {
        sources.markNotified(alert.id());
        sent++;
      }
    }
    return sent;
  }

  boolean send(String text) {
    try {
      Map<String, Object> body = format.equals("telegram") ? Map.of("chat_id", telegramChatId, "text", text) : Map.of("text", text);
      var request = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(10)).header("Content-Type", "application/json")
          .POST(HttpRequest.BodyPublishers.ofString(LoanRuleRepository.JSON.writeValueAsString(body))).build();
      int status = http.send(request, HttpResponse.BodyHandlers.discarding()).statusCode();
      if (status / 100 == 2) return true;
      log.warn("대출 규정 알림 웹훅 응답 {}", status);
    } catch (Exception e) {
      log.warn("대출 규정 알림 웹훅 실패: {}", e.getMessage());
    }
    return false;
  }

  public static String label(String kind) {
    return switch (kind) {
      case "SOURCE_CHANGED" -> "출처 내용 변경";
      case "NEW_DRAFTS" -> "검토할 규정 후보";
      case "FETCH_FAILED" -> "수집 실패";
      case "STRUCTURE_CHANGED" -> "페이지 구조 변경 의심";
      case "ROBOTS_BLOCKED" -> "robots.txt 차단";
      case "MANUAL_CHECK_DUE" -> "수동 확인 필요";
      case "RULE_EXPIRING" -> "규정 시행 종료 임박";
      case "EXTRACTION_REJECTED" -> "자동 추출 후보 탈락";
      case "MISSING_KEY" -> "API 키 없음";
      default -> kind;
    };
  }
}
