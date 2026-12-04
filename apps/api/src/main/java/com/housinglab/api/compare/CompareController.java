package com.housinglab.api.compare;

import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** 매수 vs 전세+투자. 입력값(가진 돈·대출)은 저장하지 않는다. */
@RestController
public class CompareController {
  private final CompareService service;

  public CompareController(CompareService service) {
    this.service = service;
  }

  @PostMapping("/api/v1/compare")
  CompareService.Response compare(@RequestBody CompareService.Request request) {
    return service.compare(request);
  }
}
