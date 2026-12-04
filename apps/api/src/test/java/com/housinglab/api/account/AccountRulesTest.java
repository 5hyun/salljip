package com.housinglab.api.account;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Map;
import org.junit.jupiter.api.Test;

class AccountRulesTest {
  @Test
  void loanIncomeAndAssetsAreNeverSaved() {
    assertThatThrownBy(() -> AccountService.rejectPersonalFinance(Map.of("month", "2021-11", "income", 5000)))
        .hasMessageContaining("소득·자산");
    assertThatThrownBy(() -> AccountService.rejectPersonalFinance(Map.of("loan", Map.of("applicant_krw", 1)))).hasMessageContaining("소득·자산");
    AccountService.rejectPersonalFinance(Map.of("month", "2021-11", "equityKrw", 300_000_000, "loanKrw", 200_000_000));
  }

  @Test
  void nicknames() {
    assertThat(AccountService.validNickname(" 우리집 ")).isEqualTo("우리집");
    assertThatThrownBy(() -> AccountService.validNickname("a")).isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> AccountService.validNickname("운영자임")).hasMessageContaining("쓸 수 없는");
    assertThat(AccountService.defaultNickname("🏠")).startsWith("이웃");
    assertThat(AccountService.defaultNickname("가나다라마바사아자차카타파하")).hasSize(12);
  }

  @Test
  void returnToOnlyAllowsOwnPaths() {
    assertThat(AuthController.safeReturnTo("/complex/1?x=2")).isEqualTo("/complex/1?x=2");
    assertThat(AuthController.safeReturnTo("https://evil.example")).isEqualTo("/");
    assertThat(AuthController.safeReturnTo("//evil.example")).isEqualTo("/");
    assertThat(AuthController.safeReturnTo("/\\evil")).isEqualTo("/");
    assertThat(AuthController.safeReturnTo(null)).isEqualTo("/");
  }

  @Test
  void rateLimiterRefills() {
    var r = new RateLimiter();
    long t = 0;
    for (int i = 0; i < RateLimiter.CAPACITY; i++) assertThat(r.tryAcquire("ip", t)).isTrue();
    assertThat(r.tryAcquire("ip", t)).isFalse();
    assertThat(r.tryAcquire("other", t)).isTrue();
    assertThat(r.tryAcquire("ip", t + 7_000_000_000L)).isTrue(); // 6초에 1개씩 채워짐
  }

  @Test
  void subjectHashIsKeyedAndStable() {
    assertThat(Crypto.hmac("k1", "KAKAO:1")).isEqualTo(Crypto.hmac("k1", "KAKAO:1")).isNotEqualTo(Crypto.hmac("k2", "KAKAO:1")).hasSize(64);
    assertThat(Crypto.randomToken()).hasSize(43).isNotEqualTo(Crypto.randomToken());
  }
}
