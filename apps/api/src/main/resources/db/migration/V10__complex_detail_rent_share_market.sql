-- 단지 상세·전월세·공유 카드·시장 시계열·캐시 무효화 이벤트

-- 1) 거래 배지와 전월세 값
ALTER TABLE trades ADD COLUMN monthly_rent_krw BIGINT NOT NULL DEFAULT 0;   -- 월세(전세는 0). price_krw 는 보증금
ALTER TABLE trades ADD COLUMN deal_kind VARCHAR(10);                        -- 매매: 중개거래 / 직거래
ALTER TABLE trades ADD COLUMN registered_on DATE;                           -- 매매: 등기일(신고 후 채워짐)
ALTER TABLE trades ADD COLUMN contract_kind VARCHAR(10);                    -- 전월세: 신규 / 갱신

-- 이미 받아 둔 원문(raw_trade_records)에서 배지 값을 채운다. 국토부를 다시 부르지 않는다.
UPDATE trades t
   SET deal_kind = NULLIF(btrim(r.payload_json->>'dealingGbn'), ''),
       registered_on = CASE WHEN btrim(r.payload_json->>'rgstDate') ~ '^\d{2}\.\d{2}\.\d{2}$'
                            THEN to_date(btrim(r.payload_json->>'rgstDate'), 'YY.MM.DD') END
  FROM trade_versions v JOIN raw_trade_records r ON r.id = v.raw_id
 WHERE v.trade_id = t.id AND v.version = 1 AND t.trade_type = 'SALE';

CREATE INDEX idx_trades_building_type_date ON trades(building_id, trade_type, contract_date DESC) WHERE canceled_at IS NULL;

-- 2) 검색(단지명·동네 부분 일치)
CREATE EXTENSION IF NOT EXISTS pg_trgm;
CREATE INDEX idx_buildings_name_trgm ON buildings USING gin (canonical_name gin_trgm_ops);
CREATE INDEX idx_buildings_umd ON buildings(umd_name);

-- 3) 공유 카드: 결과 요약만 저장한다. 가진 돈·대출은 사용자가 공개를 고른 경우에만 들어간다.
CREATE TABLE share_cards (
  id VARCHAR(12) PRIMARY KEY,
  kind VARCHAR(20) NOT NULL CHECK (kind IN ('THEN', 'COMPARE', 'COMPLEX')),
  payload JSONB NOT NULL,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  expires_at TIMESTAMPTZ NOT NULL
);
CREATE INDEX idx_share_cards_expires ON share_cards(expires_at);

-- 4) 시장 시계열(한국은행 ECOS 등): 월 단위 값, 출처·기준월·수집 시각을 이력으로 남긴다.
CREATE TABLE market_series_points (
  series_code VARCHAR(40) NOT NULL,
  period CHAR(7) NOT NULL,                -- YYYY-MM
  value NUMERIC(20, 6) NOT NULL,
  unit VARCHAR(20) NOT NULL,
  source VARCHAR(100) NOT NULL,
  source_url TEXT NOT NULL,
  fetched_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  PRIMARY KEY (series_code, period)
);

-- 5) 수집 완료 이벤트(아웃박스). worker 가 쓰고, 캐시 무효화 등 후속 처리를 멱등하게 한 번만 한다.
CREATE TABLE outbox_events (
  id BIGSERIAL PRIMARY KEY,
  kind VARCHAR(40) NOT NULL,
  payload JSONB NOT NULL DEFAULT '{}'::jsonb,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  processed_at TIMESTAMPTZ
);
CREATE INDEX idx_outbox_pending ON outbox_events(created_at) WHERE processed_at IS NULL;

-- 6) 출처 등록
INSERT INTO source_licenses(source_id, provider, dataset, permission, allowed_public, allowed_commercial, attribution, license_url, reviewed_at, notes) VALUES
  ('MOLIT_APT_RENT', '국토교통부', '아파트 전월세 실거래가 자료', 'PUBLIC_ALLOWED', TRUE, TRUE,
   '출처: 국토교통부 실거래가 공개시스템(공공데이터포털)', 'https://www.data.go.kr/data/15126474/openapi.do', DATE '2026-12-04', '이용허락범위 제한 없음. 활용신청 필요'),
  ('BOK_ECOS', '한국은행', '경제통계시스템(ECOS) Open API', 'REVIEWING', TRUE, FALSE,
   '출처: 한국은행 경제통계시스템(ECOS)', 'https://ecos.bok.or.kr/api/', DATE '2026-12-04', '출처 표시 조건 확인 필요'),
  ('HF_DIDIMDOL_RATE', '한국주택금융공사', '디딤돌대출 금리정보', 'PUBLIC_ALLOWED', TRUE, TRUE,
   '출처: 한국주택금융공사(공공데이터포털)', 'https://www.data.go.kr/data/15082028/openapi.do', DATE '2026-12-04', '활용신청 필요')
ON CONFLICT (source_id) DO NOTHING;

-- 7) 디딤돌 금리 공식 API 출처(값은 draft 로만 들어가고 사람이 승인해야 계산에 쓰인다)
INSERT INTO loan_sources(id, name, tier, kind, url, interval_hours, parser, expect_marker, enabled, terms_note) VALUES
  ('HF_DIDIMDOL_RATE', '한국주택금융공사 디딤돌대출 금리(오픈API)', 1, 'API', 'https://apis.data.go.kr/B551408/didimdol-loan-rate/didimdol-info', 24,
   'HF_DIDIMDOL_RATE', NULL, TRUE, '공공데이터포털 오픈API(DATA_GO_KR_API_KEY, 활용신청 필요). 소득 구간이 현재 공시와 다를 수 있음')
ON CONFLICT (id) DO NOTHING;

-- 8) 페이지 표에서 규칙대로 읽은 값(SCRAPE)도 draft 로만 넣는다
ALTER TABLE loan_rules DROP CONSTRAINT IF EXISTS loan_rules_origin_check;
ALTER TABLE loan_rules ADD CONSTRAINT loan_rules_origin_check CHECK (origin IN ('SEED', 'LLM', 'API', 'MANUAL', 'SCRAPE'));
