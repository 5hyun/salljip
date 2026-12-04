package com.housinglab.api.loan;

import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * 소득은 금리 구간을 고르는 데만 쓰고 저장·기록하지 않는다.
 * 주소(쿼리)에 실으면 접속 로그에 남을 수 있어 본문(POST)으로 받는다.
 */
@RestController
public class RateSuggestionController {
  private final RateSuggestionService service;

  public RateSuggestionController(RateSuggestionService service) {
    this.service = service;
  }

  public record Request(String product, Long incomeKrw, Integer maturity) {}

  @PostMapping("/api/v1/loans/rate-suggestion")
  RateSuggestionService.Suggestion suggest(@RequestBody Request req) {
    int maturity = req.maturity() == null ? 30 : req.maturity();
    if (maturity < 1 || maturity > 50) throw new IllegalArgumentException("만기는 1~50년이에요.");
    return service.suggest(req.product(), req.incomeKrw(), maturity);
  }
}
