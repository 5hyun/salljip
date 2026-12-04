package com.housinglab.api.share;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.node.ObjectNode;

class ShareServiceTest {
  private static ObjectNode json(String s) {
    return (ObjectNode) ShareService.JSON.readTree(s);
  }

  @Test
  void removesIncomeAndAssetsAlwaysEvenWhenAmountsShown() {
    var clean = ShareService.sanitize(json("""
        {"showAmounts":true,"equityKrw":300000000,"incomeKrw":70000000,"nested":{"assetsKrw":1,"netAssetsKrw":2,"income":3}}"""));
    assertThat(clean.has("incomeKrw")).isFalse();
    assertThat(clean.get("nested").has("assetsKrw")).isFalse();
    assertThat(clean.get("nested").has("netAssetsKrw")).isFalse();
    assertThat(clean.get("nested").has("income")).isFalse();
    assertThat(clean.get("equityKrw").asLong()).isEqualTo(300_000_000L);
  }

  @Test
  void hidesPersonalAmountsByDefaultIncludingDerivedNetWorth() {
    var clean = ShareService.sanitize(json("""
        {"equityKrw":300000000,"loanKrw":1,"rows":[{"key":"BUY","gainPercent":12.5,"finalNetWorthKrw":5,"gainKrw":6}],
         "latest":{"priceKrw":735000000}}"""));
    assertThat(clean.has("equityKrw")).isFalse();
    assertThat(clean.has("loanKrw")).isFalse();
    assertThat(clean.get("rows").get(0).has("finalNetWorthKrw")).isFalse();
    assertThat(clean.get("rows").get(0).has("gainKrw")).isFalse();
    assertThat(clean.get("rows").get(0).get("gainPercent").asDouble()).isEqualTo(12.5);
    // 공개 실거래가는 그대로
    assertThat(clean.get("latest").get("priceKrw").asLong()).isEqualTo(735_000_000L);
  }

  @Test
  void rateLimitsPerClient() {
    var service = new ShareService(null);
    for (int i = 0; i < 20; i++) service.limit("1.2.3.4");
    assertThatThrownBy(() -> service.limit("1.2.3.4")).isInstanceOf(ResponseStatusException.class);
    service.limit("5.6.7.8");
  }
}
