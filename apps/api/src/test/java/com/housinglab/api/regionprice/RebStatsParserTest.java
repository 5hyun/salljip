package com.housinglab.api.regionprice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.housinglab.api.regionprice.RegionPriceModels.Region;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

class RebStatsParserTest {
  // 2026-11 실제 호출 응답 모양(값은 2026년 10월 서울 중위·평균)
  static final String OK = """
      {"SttsApiTblData":[{"head":[{"list_total_count":2},{"RESULT":{"CODE":"INFO-000","MESSAGE":"정상 처리되었습니다."}}]},
       {"row":[{"STATBL_ID":"A_2024_00062","DTACYCLE_CD":"MM","WRTTIME_IDTFR_ID":"202609","CLS_ID":500008,"CLS_NM":"서울","ITM_NM":"가격","DTA_VAL":1086000,"UI_NM":"천원"},
               {"STATBL_ID":"A_2024_00062","DTACYCLE_CD":"MM","WRTTIME_IDTFR_ID":"202610","CLS_ID":500008,"CLS_NM":"서울","ITM_NM":"가격","DTA_VAL":1105000,"UI_NM":"천원"}]}]}""";

  @Test
  void parsesRowsAndConvertsThousandWon() {
    var rows = RebStatsParser.parse(OK);
    assertThat(rows).hasSize(2);
    assertThat(rows.get(1).month()).isEqualTo("202610");
    assertThat(rows.get(1).clsId()).isEqualTo("500008");
    assertThat(RebStatsParser.toWon(rows.get(1).value(), rows.get(1).unit())).isEqualTo(1_105_000_000L);
  }

  @Test
  void meanIsAlignedToManWon() {
    // 1,368,619.73천원 → 13억 6,862만원
    assertThat(RebStatsParser.toWon(new BigDecimal("1368619.73"), "천원")).isEqualTo(1_368_620_000L);
  }

  @Test
  void emptyAndErrorResponses() {
    assertThat(RebStatsParser.parse("{\"RESULT\":{\"CODE\":\"INFO-200\",\"MESSAGE\":\"해당하는 데이터가 없습니다.\"}}")).isEmpty();
    assertThatThrownBy(() -> RebStatsParser.parse("{\"RESULT\":{\"CODE\":\"ERROR-290\",\"MESSAGE\":\"인증키가 유효하지 않습니다.\"}}"))
        .isInstanceOf(RebStatsParser.RebApiException.class).hasMessageContaining("인증키");
    assertThatThrownBy(() -> RebStatsParser.toWon(BigDecimal.ONE, "천원/㎡")).isInstanceOf(RebStatsParser.RebApiException.class);
  }

  @Test
  void regionFromSigunguCode() {
    assertThat(Region.fromRegionCode("11350")).contains(Region.SEOUL);
    assertThat(Region.fromRegionCode("41135")).contains(Region.GYEONGGI);
    assertThat(Region.fromRegionCode("28237")).contains(Region.INCHEON);
    assertThat(Region.fromRegionCode("26350")).isEmpty();
  }
}
