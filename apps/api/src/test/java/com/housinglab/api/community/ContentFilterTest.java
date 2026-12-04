package com.housinglab.api.community;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.housinglab.api.community.CommunityModels.PinRequest;
import org.junit.jupiter.api.Test;

class ContentFilterTest {
  @Test
  void collusionPhrasesAreCaught() {
    assertThat(ContentFilter.collusion("우리 단지 9억 밑으로 내놓지 맙시다")).contains("PRICE_FLOOR");
    assertThat(ContentFilter.collusion("8.5억 이하로는 절대 팔지 마세요")).contains("PRICE_FLOOR");
    assertThat(ContentFilter.collusion("12억 이상으로만 내놓읍시다")).contains("PRICE_FLOOR");
    assertThat(ContentFilter.collusion("호가 지킵시다 여러분")).contains("ASKING_PRICE");
    assertThat(ContentFilter.collusion("행복부동산 가지 마세요")).contains("BROKER_BOYCOTT");
    assertThat(ContentFilter.collusion("중개사 불매 운동")).contains("BROKER_BOYCOTT");
    assertThat(ContentFilter.collusion("가격 담합 같이 해요")).contains("COLLUSION_WORD");
  }

  @Test
  void ordinaryPostsPass() {
    assertThat(ContentFilter.collusion("지난달 9억에 거래됐다던데 맞나요?")).isEmpty();
    assertThat(ContentFilter.collusion("상계초 등교길 횡단보도 위치 아시는 분")).isEmpty();
    assertThat(ContentFilter.collusion("대출 한도 8억 아래로 나오네요")).isEmpty();
    assertThat(ContentFilter.collusion("가격 담합은 신고 대상이라고 하네요 조심해요")).isEmpty();
  }

  @Test
  void unitNumbersAndPhonesAreMasked() {
    assertThat(ContentFilter.maskPersonal("저 101동 1203호 살아요")).isEqualTo("저 ○○동 ○○호 살아요");
    assertThat(ContentFilter.maskPersonal("1203 호 앞")).isEqualTo("○○호 앞");
    assertThat(ContentFilter.maskPersonal("연락 010-1234-5678")).isEqualTo("연락 010-****-****");
    assertThat(ContentFilter.maskPersonal("3층 놀이터")).isEqualTo("3층 놀이터");
  }

  @Test
  void adsOnlyForLivingCategories() {
    CommunityService.validatePin(new PinRequest("AD", "ALL", "11350", "입주청소", "깨끗청소", "입주청소 10% 할인", "노원구 입주청소", "https://example.com", true));
    CommunityService.validatePin(new PinRequest("NOTICE", "ALL", null, null, null, "운영 규칙 안내", "담합 글은 숨겨요", null, true));
    assertThatThrownBy(() -> CommunityService.validatePin(new PinRequest("AD", "ALL", null, "분양", "OO건설", "신규 분양", "모델하우스", null, true)))
        .hasMessageContaining("생활 제휴");
    assertThatThrownBy(() -> CommunityService.validatePin(new PinRequest("AD", "ALL", null, "이사", "행복공인중개사", "이사 할인", "매물 상담도", null, true)))
        .hasMessageContaining("분양·매물·중개사");
    assertThatThrownBy(() -> CommunityService.validatePin(new PinRequest("AD", "ALL", null, "이사", "A", "t", "b", "http://x", true)))
        .hasMessageContaining("https");
  }
}
