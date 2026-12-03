-- 학교 레이어: 공공데이터(전국초중등학교위치표준데이터)와 직접 정리한 지정 목록만 저장한다.
-- 네이버 지도 API 응답(장소 검색 등)은 이 테이블들에 넣지 않는다.
CREATE TABLE schools (
  id UUID PRIMARY KEY,
  -- 표준데이터의 학교ID(예: B000011449). NEIS 행정표준코드와 다른 체계라 따로 둔다.
  source_school_id VARCHAR(20) NOT NULL,
  neis_code VARCHAR(10),
  name VARCHAR(100) NOT NULL,
  level VARCHAR(12) NOT NULL CHECK (level IN ('ELEMENTARY', 'MIDDLE', 'HIGH')),
  founding_type VARCHAR(10),
  address TEXT,
  geom geometry(Point, 4326) NOT NULL,
  source VARCHAR(100) NOT NULL,
  data_as_of DATE,
  updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX uq_schools_source_school_id ON schools(source, source_school_id);
CREATE INDEX idx_schools_geom ON schools USING GIST(geom);
CREATE INDEX idx_schools_name ON schools(name);

-- 학교별 지정·특색 프로그램. program_type 값을 늘려 다른 태그도 같은 표에 넣는다(현재: INNOVATION_FUTURE).
CREATE TABLE school_programs (
  school_id UUID NOT NULL REFERENCES schools(id) ON DELETE CASCADE,
  program_type VARCHAR(40) NOT NULL,
  designation_year INTEGER NOT NULL,
  source_url TEXT NOT NULL,
  imported_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  PRIMARY KEY (school_id, program_type, designation_year)
);
CREATE INDEX idx_school_programs_type ON school_programs(program_type, designation_year);

INSERT INTO source_licenses(source_id, provider, dataset, permission, allowed_public, allowed_commercial, attribution, license_url, reviewed_at, notes) VALUES
  ('SCHOOL_LOCATION_STD', '교육부·한국교육시설안전원', '전국초중등학교위치표준데이터', 'REVIEWING', FALSE, FALSE,
   '출처: 전국초중등학교위치표준데이터(교육부·한국교육시설안전원, 공공데이터포털)', 'https://www.data.go.kr/data/15021148/standard.do', DATE '2026-11-24',
   '공공데이터 제공표준 데이터. 포털 상세 페이지의 이용허락범위 표기 재확인 필요'),
  ('SEN_INNOVATION_FUTURE', '서울특별시교육청', '혁신미래학교 지정 공고(첨부파일 수기 정리)', 'REVIEWING', FALSE, FALSE,
   '출처: 서울특별시교육청 공고', NULL, DATE '2026-11-24',
   'API 없음. 공고 첨부파일에서 직접 정리한 CSV를 import 스크립트로 넣는다. 행마다 source_url 보관')
ON CONFLICT (source_id) DO NOTHING;
