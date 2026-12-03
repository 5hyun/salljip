-- 대출 가이드·계산기: 규정 테이블, 규정 버전, (사용자가 원할 때만) 계산 결과, 수집 출처·스냅샷, 알림.
-- 계산은 approved 규정만 쓴다. draft 는 사람이 관리자 화면에서 승인해야 반영된다.

CREATE TABLE loan_rules (
  id UUID PRIMARY KEY,
  product VARCHAR(30) NOT NULL,
  item VARCHAR(40) NOT NULL,
  value_num NUMERIC(20, 6),
  value_text TEXT,
  unit VARCHAR(12),
  conditions JSONB NOT NULL DEFAULT '{}'::jsonb,
  effective_from DATE NOT NULL,
  effective_to DATE,
  source_url TEXT NOT NULL,
  source_published_at DATE,
  version INTEGER NOT NULL DEFAULT 1,
  status VARCHAR(10) NOT NULL CHECK (status IN ('draft', 'approved', 'rejected', 'retired')),
  origin VARCHAR(10) NOT NULL CHECK (origin IN ('SEED', 'LLM', 'API', 'MANUAL')),
  evidence_quote TEXT,
  note TEXT,
  review_note TEXT,
  reviewed_by VARCHAR(60),
  reviewed_at TIMESTAMPTZ,
  supersedes_id UUID REFERENCES loan_rules(id),
  snapshot_id BIGINT,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  CHECK (value_num IS NOT NULL OR value_text IS NOT NULL),
  CHECK (effective_to IS NULL OR effective_to >= effective_from)
);
CREATE INDEX idx_loan_rules_status ON loan_rules(status);
CREATE INDEX idx_loan_rules_product_item ON loan_rules(product, item);

-- 승인할 때마다 그 시점의 승인 규정 id 묶음을 새 버전으로 남긴다. 규정 행은 고치지 않고(새 행 + retired) 버전으로 재현한다.
CREATE TABLE loan_ruleset_versions (
  id BIGSERIAL PRIMARY KEY,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  rule_ids UUID[] NOT NULL,
  hash VARCHAR(64) NOT NULL,
  created_by VARCHAR(60),
  note TEXT
);

-- 사용자가 "결과 저장"을 눌렀을 때만 저장한다(연소득 등 개인 입력 포함). 기본 90일 보관.
CREATE TABLE loan_calculation_runs (
  id UUID PRIMARY KEY,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  expires_at TIMESTAMPTZ NOT NULL,
  ruleset_version_id BIGINT NOT NULL REFERENCES loan_ruleset_versions(id),
  engine_version VARCHAR(30) NOT NULL,
  as_of_date DATE NOT NULL,
  request_json JSONB NOT NULL,
  response_json JSONB NOT NULL
);
CREATE INDEX idx_loan_runs_expires ON loan_calculation_runs(expires_at);

CREATE TABLE loan_sources (
  id VARCHAR(40) PRIMARY KEY,
  name VARCHAR(100) NOT NULL,
  tier SMALLINT NOT NULL CHECK (tier IN (1, 2)),
  kind VARCHAR(10) NOT NULL CHECK (kind IN ('API', 'PAGE', 'NEWS')),
  url TEXT NOT NULL,
  interval_hours INTEGER NOT NULL DEFAULT 24,
  parser VARCHAR(40) NOT NULL,
  expect_marker TEXT,
  enabled BOOLEAN NOT NULL DEFAULT TRUE,
  terms_note TEXT,
  robots_allowed BOOLEAN,
  robots_checked_at TIMESTAMPTZ,
  last_attempt_at TIMESTAMPTZ,
  last_success_at TIMESTAMPTZ,
  last_changed_at TIMESTAMPTZ,
  last_error TEXT,
  consecutive_failures INTEGER NOT NULL DEFAULT 0
);

CREATE TABLE loan_source_snapshots (
  id BIGSERIAL PRIMARY KEY,
  source_id VARCHAR(40) NOT NULL REFERENCES loan_sources(id),
  fetched_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  http_status INTEGER,
  content_hash VARCHAR(64) NOT NULL,
  body TEXT,
  diff TEXT,
  changed BOOLEAN NOT NULL
);
CREATE INDEX idx_loan_snapshots_source ON loan_source_snapshots(source_id, fetched_at DESC);

CREATE TABLE loan_alerts (
  id BIGSERIAL PRIMARY KEY,
  kind VARCHAR(30) NOT NULL,
  source_id VARCHAR(40),
  message TEXT NOT NULL,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  notified_at TIMESTAMPTZ,
  resolved_at TIMESTAMPTZ
);
CREATE INDEX idx_loan_alerts_open ON loan_alerts(kind, source_id) WHERE resolved_at IS NULL;

-- 수집 대상. robots.txt(2026-11-24 확인)와 이용약관을 지키고, API·공개 파일이 있으면 그것을 먼저 쓴다.
-- 은행연합회 소비자포털은 robots.txt 가 전체 차단(Disallow: /)이라 넣지 않고 금감원 금융상품한눈에 API를 쓴다.
INSERT INTO loan_sources(id, name, tier, kind, url, interval_hours, parser, expect_marker, enabled, terms_note) VALUES
  ('FSC_PRESS', '금융위원회 보도자료', 1, 'PAGE', 'https://www.fsc.go.kr/no010101', 24, 'PAGE_TEXT', '보도자료', TRUE,
   'robots.txt 전체 허용. 목록 변화 감지 후 대출 규제 관련 문서만 LLM 추출'),
  ('NHUF_DIDIMDOL', '주택도시기금 내집마련 디딤돌대출', 1, 'PAGE', 'https://nhuf.molit.go.kr/FP/FP05/FP0503/FP05030101.jsp', 24, 'PAGE_TEXT', '대출대상', TRUE,
   'robots.txt 허용. 금리표는 스크립트로 채워져 정적 수집에 안 잡힘(월 1회 수동 확인 알림)'),
  ('NHUF_NEWBORN', '주택도시기금 신생아 특례 디딤돌대출', 1, 'PAGE', 'https://nhuf.molit.go.kr/FP/FP05/FP0503/FP05030801.jsp', 24, 'PAGE_TEXT', '대출대상', TRUE,
   'robots.txt 허용. 금리표는 스크립트로 채워져 정적 수집에 안 잡힘(월 1회 수동 확인 알림)'),
  ('HF_ULOAN_RATE', '한국주택금융공사 u-보금자리론 금리(오픈API)', 1, 'API', 'https://apis.data.go.kr/B551408/u-loan-rate/uloan-info', 24, 'HF_ULOAN_RATE', NULL, TRUE,
   '공공데이터포털 오픈API(DATA_GO_KR_API_KEY). 10·15·20·30년 금리'),
  ('HF_PRODUCT', '한국주택금융공사 보금자리론 상품소개', 1, 'PAGE', 'http://www.hf.go.kr/ko/sub01/sub01_01_01.do', 24, 'PAGE_TEXT', '대출요건', TRUE,
   'robots.txt 허용(일부 경로 제외)'),
  ('HF_RATE_PAGE', '한국주택금융공사 보금자리론 금리안내', 1, 'PAGE', 'http://www.hf.go.kr/ko/sub01/sub01_01_04.do', 24, 'PAGE_TEXT', '기준금리', TRUE,
   '40·50년 금리와 우대·가산금리 변경 감지용'),
  ('FSS_MORTGAGE', '금융감독원 금융상품한눈에 주택담보대출(오픈API)', 1, 'API', 'https://finlife.fss.or.kr/finlifeapi/mortgageLoanProductsSearch.json', 720, 'FSS_MORTGAGE', NULL, TRUE,
   '금감원 오픈API(FINLIFE_API_KEY). 공시월 단위라 30일 주기'),
  ('NEWS_SIGNAL', '뉴스 검색(규정 변경 신호)', 2, 'NEWS', 'https://openapi.naver.com/v1/search/news.json', 24, 'NAVER_NEWS', NULL, FALSE,
   '2순위: 확정값으로 쓰지 않고 "바뀌었을 수 있음" 알림만. 네이버 검색 API 키가 있어야 켜진다');
