package com.housinglab.api.regionprice;

import static com.housinglab.api.regionprice.RegionPriceModels.*;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 지도 위 "서울 아파트 시세(중위·평균)" 표시용. */
@RestController
public class RegionPriceController {
  private final RegionPriceService service;

  public RegionPriceController(RegionPriceService service) {
    this.service = service;
  }

  @GetMapping("/api/v1/region-prices")
  RegionPriceResponse regionPrice(@RequestParam String regionCode) {
    if (!regionCode.matches("\\d{2,10}")) throw new IllegalArgumentException("regionCode는 숫자여야 합니다.");
    return service.forRegionCode(regionCode);
  }
}
