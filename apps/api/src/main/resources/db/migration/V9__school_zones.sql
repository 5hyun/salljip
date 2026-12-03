-- 초등학교 통학구역(학구도). 한국교육시설안전원 학구도 공공데이터 중 초등학교통학구역(SHP)과 학교학구도연계정보(CSV).
-- V6~V8은 다른 브랜치(대출·지역 시세)가 쓰고 있어 이 마이그레이션은 V9로 둔다.
-- 구역끼리 겹치지 않는다. 공동통학구역은 별도 구역이며 연결된 학교가 2곳 이상이다.
CREATE TABLE school_zones (
  zone_id VARCHAR(20) PRIMARY KEY,           -- 학구ID(예: Z000100032)
  name VARCHAR(200) NOT NULL,                -- 예: 서울상원초통학구역
  shared BOOLEAN NOT NULL,                   -- 공동통학구역 여부(HAKGUDO_GB = 1)
  education_office VARCHAR(50),
  geom geometry(MultiPolygon, 4326) NOT NULL,
  data_as_of DATE,
  updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX idx_school_zones_geom ON school_zones USING GIST(geom);

-- 학구와 학교의 연결. 학교ID는 schools.source_school_id 와 같은 체계(표준데이터 학교ID)다.
CREATE TABLE school_zone_schools (
  zone_id VARCHAR(20) NOT NULL REFERENCES school_zones(zone_id) ON DELETE CASCADE,
  source_school_id VARCHAR(20) NOT NULL,
  school_name VARCHAR(100) NOT NULL,
  PRIMARY KEY (zone_id, source_school_id)
);
CREATE INDEX idx_school_zone_schools_school ON school_zone_schools(source_school_id);

INSERT INTO source_licenses(source_id, provider, dataset, permission, allowed_public, allowed_commercial, attribution, license_url, reviewed_at, notes) VALUES
  ('SCHOOL_ZONE_ELEM', '한국교육시설안전원', '초등학교통학구역(학구도 SHP)', 'PUBLIC_ALLOWED', TRUE, TRUE,
   '출처: 한국교육시설안전원 초등학교통학구역(공공데이터포털)', 'https://www.data.go.kr/data/15159265/fileData.do', DATE '2026-12-03',
   '이용허락범위 제한 없음. 매년 3월·9월 배포'),
  ('SCHOOL_ZONE_LINK', '한국교육시설안전원', '학교학구도연계정보', 'PUBLIC_ALLOWED', TRUE, TRUE,
   '출처: 한국교육시설안전원 학교학구도연계정보(공공데이터포털)', 'https://www.data.go.kr/data/15159266/fileData.do', DATE '2026-12-03',
   '이용허락범위 제한 없음. 매년 3월·9월 배포')
ON CONFLICT (source_id) DO NOTHING;
