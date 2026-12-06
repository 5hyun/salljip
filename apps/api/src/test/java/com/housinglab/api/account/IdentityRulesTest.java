package com.housinglab.api.account;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class IdentityRulesTest {
  static final JsonMapper JSON = JsonMapper.builder().build();

  @Test
  void ageIsCountedInFullYears() {
    var today = LocalDate.of(2026, 12, 6);
    assertThat(IdentityService.atLeast(LocalDate.of(2012, 12, 6), today, 14)).isTrue(); // 오늘 만 14세
    assertThat(IdentityService.atLeast(LocalDate.of(2012, 12, 7), today, 14)).isFalse(); // 내일 생일
    assertThat(IdentityService.atLeast(LocalDate.of(1990, 1, 1), today, 14)).isTrue();
  }

  @Test
  void onlyVerifiedResultsForOurRequestPass() {
    var ok = JSON.readTree("""
        {"status":"VERIFIED","id":"idv-1","storeId":"store-a","verifiedCustomer":{"ci":"CI-VALUE","birthDate":"1990-05-01","name":"홍길동","phoneNumber":"01000000000"}}""");
    var v = PortOneIdentityClient.parse(ok, "idv-1", "store-a");
    assertThat(v.ci()).isEqualTo("CI-VALUE");
    assertThat(v.birthDate()).isEqualTo(LocalDate.of(1990, 5, 1));
    assertThat(v.toString()).doesNotContain("CI-VALUE"); // 로그에 찍혀도 CI가 안 보이게

    assertThatThrownBy(() -> PortOneIdentityClient.parse(ok, "idv-2", "store-a")).hasMessageContaining("번호"); // 남의 인증 번호
    assertThatThrownBy(() -> PortOneIdentityClient.parse(ok, "idv-1", "store-b")).hasMessageContaining("상점");
    assertThatThrownBy(() -> PortOneIdentityClient.parse(JSON.readTree("""
        {"status":"READY","id":"idv-1","verifiedCustomer":{}}"""), "idv-1", "store-a")).hasMessageContaining("끝나지");
    assertThatThrownBy(() -> PortOneIdentityClient.parse(JSON.readTree("""
        {"status":"VERIFIED","id":"idv-1","verifiedCustomer":{"birthDate":"1990-05-01"}}"""), "idv-1", "store-a")).hasMessageContaining("CI");
    assertThatThrownBy(() -> PortOneIdentityClient.parse(JSON.readTree("""
        {"status":"VERIFIED","id":"idv-1","verifiedCustomer":{"ci":"x"}}"""), "idv-1", "store-a")).hasMessageContaining("생년월일");
  }

  @Test
  void resetRequestNeverPrintsPassword() {
    assertThat(new IdentityController.ResetRequest("idv", "me", "secret-pass").toString()).doesNotContain("secret");
  }
}
