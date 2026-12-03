-- 시도별 아파트 매매 시세(한국부동산원 전국주택가격동향조사 월간, R-ONE Open API).
-- 표본조사 기반 시세라 실거래가와 다르며, 한국부동산원은 평균·중위 가격을 참고용으로 안내한다.
CREATE TABLE region_price_stats (
  region_code VARCHAR(20) NOT NULL,
  stat_month CHAR(6) NOT NULL,
  median_krw BIGINT,
  mean_krw BIGINT,
  source VARCHAR(200) NOT NULL,
  fetched_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  PRIMARY KEY (region_code, stat_month)
);
