package com.housinglab.api.loan;

import com.housinglab.api.usage.ApiProvider;
import com.housinglab.api.usage.ApiUsageRecorder;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.core.type.TypeReference;

/**
 * OpenAI 구조화 출력으로 규정 후보를 뽑는다. OPENAI_API_KEY 가 없으면 꺼진다.
 * 결과는 RuleExtraction.validate 를 통과한 것만 draft 가 되고, draft 도 승인 전에는 계산에 쓰이지 않는다.
 */
@Component
public class LlmRuleExtractor {
  static final int MAX_INPUT_CHARS = 24_000;
  private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
  private final String apiKey;
  private final String model;
  private final ApiUsageRecorder usage;

  public LlmRuleExtractor(@Value("${housing-lab.loan.openai-api-key:}") String apiKey,
      @Value("${housing-lab.loan.llm-model:gpt-4.1-mini}") String model, ApiUsageRecorder usage) {
    this.apiKey = apiKey.trim();
    this.model = model;
    this.usage = usage;
  }

  public boolean enabled() { return !apiKey.isEmpty(); }

  public String model() { return model; }

  public List<RuleExtraction.Candidate> extract(String sourceName, String diff, String text) throws Exception {
    if (!enabled()) return List.of();
    String input = "출처: " + sourceName + "\n\n[바뀐 줄]\n" + (diff == null ? "(처음 수집)" : diff) + "\n\n[원문]\n"
        + (text.length() > MAX_INPUT_CHARS ? text.substring(0, MAX_INPUT_CHARS) : text);
    var body = Map.of(
        "model", model,
        "temperature", 0,
        "messages", List.of(Map.of("role", "system", "content", RuleExtraction.SYSTEM_PROMPT), Map.of("role", "user", "content", input)),
        "response_format", Map.of("type", "json_schema", "json_schema", Map.of("name", "loan_rule_candidates", "strict", true, "schema", RuleExtraction.schema())));
    var request = HttpRequest.newBuilder(URI.create("https://api.openai.com/v1/chat/completions"))
        .timeout(Duration.ofSeconds(60))
        .header("Authorization", "Bearer " + apiKey)
        .header("Content-Type", "application/json")
        .POST(HttpRequest.BodyPublishers.ofString(LoanRuleRepository.JSON.writeValueAsString(body)))
        .build();
    HttpResponse<String> response;
    try {
      response = http.send(request, HttpResponse.BodyHandlers.ofString());
    } catch (Exception e) {
      usage.failure(ApiProvider.OPENAI);
      throw e;
    }
    if (response.statusCode() / 100 != 2) {
      usage.failure(ApiProvider.OPENAI);
      throw new IllegalStateException("OpenAI 응답 " + response.statusCode());
    }
    usage.success(ApiProvider.OPENAI);
    var root = LoanRuleRepository.JSON.readTree(response.body());
    String content = root.path("choices").path(0).path("message").path("content").asString("");
    return parseCandidates(content);
  }

  static List<RuleExtraction.Candidate> parseCandidates(String content) {
    if (content == null || content.isBlank()) return List.of();
    Map<String, List<RuleExtraction.Candidate>> parsed =
        LoanRuleRepository.JSON.readValue(content, new TypeReference<Map<String, List<RuleExtraction.Candidate>>>() {});
    var list = parsed.get("candidates");
    if (list == null) return List.of();
    var out = new ArrayList<RuleExtraction.Candidate>();
    for (var c : list) {
      if (c == null) continue;
      var cond = new java.util.TreeMap<String, String>();
      if (c.conditions() != null) c.conditions().forEach((k, v) -> { if (v != null) cond.put(k, v); });
      out.add(new RuleExtraction.Candidate(c.product(), c.item(), c.valueNum(), c.valueText(), c.unit(), cond, c.effectiveFrom(),
          c.evidenceQuote(), c.note()));
    }
    return out;
  }
}
