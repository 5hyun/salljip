package com.housinglab.api.complex;

import static com.housinglab.api.complex.ComplexModels.*;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class ComplexController {
  private final ComplexService service;

  public ComplexController(ComplexService service) {
    this.service = service;
  }

  /** 처음 화면 아랫줄 "언제 자료까지 반영됐는지". */
  @GetMapping("/api/v1/status")
  java.util.Map<String, String> status() {
    String asOf = service.dataAsOf();
    return asOf == null ? java.util.Map.of("source", SOURCE) : java.util.Map.of("dataAsOf", asOf, "source", SOURCE);
  }

  @GetMapping("/api/v1/complexes/{id}")
  ComplexDetail detail(@PathVariable String id) {
    return service.detail(id);
  }

  /** 거래 표. "더보기"는 page 를 올려 이어서 받는다(무한스크롤 없음). 취소 거래도 배지와 함께 보여 준다. */
  @GetMapping("/api/v1/complexes/{id}/trades")
  TradePage trades(@PathVariable String id,
      @RequestParam(defaultValue = "SALE") String type,
      @RequestParam(required = false) String areas,
      @RequestParam(defaultValue = "all") String period,
      @RequestParam(defaultValue = "recent") String sort,
      @RequestParam(defaultValue = "0") int page,
      @RequestParam(defaultValue = "10") int size) {
    return service.trades(id, type, parseAreas(areas), period, sort, page, size);
  }

  @GetMapping("/api/v1/complexes/{id}/series")
  Series series(@PathVariable String id,
      @RequestParam(defaultValue = "SALE") String type,
      @RequestParam(required = false) String areas,
      @RequestParam(defaultValue = "3y") String period) {
    return service.series(id, type, parseAreas(areas), period);
  }

  @GetMapping("/api/v1/search")
  SearchResult search(@RequestParam(defaultValue = "") String q) {
    return service.search(q);
  }

  static List<BigDecimal> parseAreas(String areas) {
    if (areas == null || areas.isBlank()) return List.of();
    try {
      var list = Arrays.stream(areas.split(",")).map(String::trim).filter(s -> !s.isEmpty()).map(BigDecimal::new).toList();
      if (list.size() > 20) throw new IllegalArgumentException("면적은 20개까지 고를 수 있어요.");
      return list;
    } catch (NumberFormatException e) {
      throw new IllegalArgumentException("면적은 숫자여야 해요.");
    }
  }
}
