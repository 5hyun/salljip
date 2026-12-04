package com.housinglab.api.usage;

/** 사용량을 세는 외부 API. */
public enum ApiProvider {
  MOLIT("국토부 실거래가", "https://www.data.go.kr"),
  VWORLD("브이월드 지오코더", "https://www.vworld.kr"),
  SEOUL_OPEN_DATA("서울 열린데이터", "https://data.seoul.go.kr"),
  NAVER_MAP("네이버 지도", "https://console.ncloud.com"),
  SCHOOL_LOCATION("학교위치 표준데이터", "https://www.data.go.kr"),
  HF_ULOAN_RATE("주택금융공사 u-보금자리론 금리", "https://www.data.go.kr"),
  FINLIFE("금감원 금융상품한눈에", "https://finlife.fss.or.kr"),
  OPENAI("OpenAI(대출 규정 후보 추출)", "https://platform.openai.com/usage"),
  REB_RONE("한국부동산원 R-ONE 부동산통계", "https://www.reb.or.kr/r-one/"),
  ECOS("한국은행 ECOS", "https://ecos.bok.or.kr/api/"),
  HF_DIDIMDOL_RATE("주택금융공사 디딤돌 금리", "https://www.data.go.kr");

  private final String label;
  private final String consoleUrl;

  ApiProvider(String label, String consoleUrl) {
    this.label = label;
    this.consoleUrl = consoleUrl;
  }

  public String label() { return label; }

  public String consoleUrl() { return consoleUrl; }
}
