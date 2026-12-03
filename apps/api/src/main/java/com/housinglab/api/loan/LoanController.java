package com.housinglab.api.loan;

import static com.housinglab.api.loan.LoanModels.*;

import jakarta.validation.Valid;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 공개된 규정 기준 예상 한도·상환액. 승인 판정이 아니다.
 * 요청 본문(연소득 등)은 저장하지 않고 로그에도 남기지 않는다. save=true 일 때만 계산 결과를 보관한다.
 */
@RestController
@RequestMapping("/api/v1/loans")
public class LoanController {
  private final LoanService service;

  public LoanController(LoanService service) {
    this.service = service;
  }

  @PostMapping("/estimate")
  EstimateResponse estimate(@Valid @RequestBody EstimateRequest request) {
    return service.estimate(request);
  }

  @GetMapping("/rules")
  LoanService.GuideRules rules(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate asOf) {
    return service.rules(asOf);
  }

  @GetMapping("/runs/{id}")
  LoanService.RunResult run(@PathVariable UUID id) {
    return service.run(id);
  }
}
