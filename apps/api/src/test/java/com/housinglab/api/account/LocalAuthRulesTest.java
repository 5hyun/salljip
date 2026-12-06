package com.housinglab.api.account;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class LocalAuthRulesTest {
  static final String PEPPER = "test-pepper-0123456789abcdefghijklmnopqrstuvwxyz";

  @Test
  void hashUsesSaltAndPepperAndVerifies() {
    var h = new PasswordHasher(PEPPER, "");
    String a = h.hash("올바른 비밀번호 123");
    String b = h.hash("올바른 비밀번호 123");
    assertThat(a).startsWith("$argon2id$v=19$m=19456,t=2,p=1$k=").doesNotContain("올바른");
    assertThat(a).isNotEqualTo(b); // 사용자마다 salt가 달라 같은 비밀번호도 해시가 다름
    assertThat(h.verify("올바른 비밀번호 123", Optional.of(a))).isTrue();
    assertThat(h.verify("올바른 비밀번호 124", Optional.of(a))).isFalse();
    assertThat(h.verify("아무거나", Optional.empty())).isFalse(); // 없는 아이디
    assertThat(h.needsRehash(a)).isFalse();
  }

  @Test
  void wrongPepperCannotVerify() {
    String stored = new PasswordHasher(PEPPER, "").hash("secret-pass-1");
    var other = new PasswordHasher("another-pepper-0123456789abcdefghijklmnop", "");
    assertThat(other.verify("secret-pass-1", Optional.of(stored))).isFalse(); // DB만 새면 검증 불가
  }

  @Test
  void pepperRotationStillVerifiesAndAsksForRehash() {
    String stored = new PasswordHasher(PEPPER, "").hash("secret-pass-1");
    var rotated = new PasswordHasher("new-pepper-0123456789abcdefghijklmnopqrstu", PEPPER);
    assertThat(rotated.verify("secret-pass-1", Optional.of(stored))).isTrue();
    assertThat(rotated.needsRehash(stored)).isTrue();
  }

  @Test
  void unicodeIsNormalized() {
    var h = new PasswordHasher(PEPPER, "");
    String stored = h.hash("ｐａｓｓｗｏｒｄ-한글-9"); // 전각 문자
    assertThat(h.verify("password-한글-9", Optional.of(stored))).isTrue();
  }

  @Test
  void tamperedOrForeignHashesAreRejected() {
    var h = new PasswordHasher(PEPPER, "");
    assertThat(PasswordHasher.parse("$argon2id$v=19$m=999999999,t=2,p=1$k=abcd$AAAAAAAAAAAAAAAAAAAAAA$AAAAAAAAAAAAAAAAAAAAAA")).isEmpty();
    assertThat(PasswordHasher.parse("$2a$10$abcdefghijklmnopqrstuv")).isEmpty();
    assertThat(h.verify("x", Optional.of("garbage"))).isFalse();
  }

  @Test
  void pepperMustBeLongOrDisabled() {
    assertThat(new PasswordHasher("", "").enabled()).isFalse();
    assertThatThrownBy(() -> new PasswordHasher("short", "")).isInstanceOf(IllegalStateException.class);
  }

  @Test
  void usernameRules() {
    assertThat(LocalAuthService.normalizeUsername("  My_Home1 ")).isEqualTo("my_home1");
    assertThatThrownBy(() -> LocalAuthService.normalizeUsername("ab")).isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> LocalAuthService.normalizeUsername("한글아이디")).isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> LocalAuthService.normalizeUsername("a'; drop table--")).isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void passwordRules() {
    LocalAuthService.checkPassword("myhome", "봄날 이사 가는 날 2026");
    assertThatThrownBy(() -> LocalAuthService.checkPassword("myhome", "short1")).hasMessageContaining("10자 이상");
    assertThatThrownBy(() -> LocalAuthService.checkPassword("myhome", "x".repeat(65))).hasMessageContaining("64자");
    assertThatThrownBy(() -> LocalAuthService.checkPassword("myhome", "MyHome-2026!!")).hasMessageContaining("아이디");
    assertThatThrownBy(() -> LocalAuthService.checkPassword("someone", "1q2w3e4r5t")).hasMessageContaining("흔하거나");
    assertThatThrownBy(() -> LocalAuthService.checkPassword("someone", "abababababab")).hasMessageContaining("흔하거나");
  }

  @Test
  void lockoutGrowsAndCaps() {
    assertThat(LocalAuthService.lockFor(4)).isEqualTo(Duration.ZERO);
    assertThat(LocalAuthService.lockFor(5)).isEqualTo(Duration.ofMinutes(1));
    assertThat(LocalAuthService.lockFor(6)).isEqualTo(Duration.ofMinutes(2));
    assertThat(LocalAuthService.lockFor(50)).isEqualTo(Duration.ofMinutes(60));
  }

  @Test
  void requestNeverPrintsPassword() {
    assertThat(new AuthController.LocalAuthRequest("me", "hunter2-secret").toString()).doesNotContain("hunter2").doesNotContain("me,");
  }
}
