package com.housinglab.api.market;

/** 비교·금리 자동 입력에 쓰는 한국은행 ECOS 월별 시계열. 코드는 2026-12-04 ECOS 항목 목록으로 확인. */
public enum MarketSeries {
  KOSPI("901Y014", "1070000", null, "KOSPI 월말 종가", "1980.01.04=100"),
  US_STOCK("902Y002", "USA", null, "미국 주가지수(ECOS 국제 주요국 주가지수)", "2015=100"),
  USDKRW("731Y004", "0000001", "0000100", "원/달러 환율(월평균)", "원"),
  DEPOSIT_RATE("121Y002", "BEABAA211", null, "예금은행 정기예금 금리(신규취급액)", "연%"),
  MORTGAGE_RATE("121Y006", "BECBLA0302", null, "예금은행 주택담보대출 금리(신규취급액)", "연%");

  public final String statCode;
  public final String itemCode;
  public final String itemCode2;
  public final String label;
  public final String unit;

  MarketSeries(String statCode, String itemCode, String itemCode2, String label, String unit) {
    this.statCode = statCode;
    this.itemCode = itemCode;
    this.itemCode2 = itemCode2;
    this.label = label;
    this.unit = unit;
  }

  public String code() { return "ECOS_" + name(); }
  public String sourceUrl() { return "https://ecos.bok.or.kr/#/SearchStat?statCode=" + statCode; }
}
