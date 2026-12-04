-- 회원: 소셜 로그인만. 받는 정보는 제공자 + 식별값(HMAC) + 닉네임 + 약관 동의 기록뿐(이메일·전화·생년월일·성별 없음).
CREATE TABLE app_users (
  id UUID PRIMARY KEY,
  provider VARCHAR(10) NOT NULL CHECK (provider IN ('KAKAO','NAVER','APPLE','DEV')),
  subject_hash VARCHAR(64) NOT NULL,
  nickname VARCHAR(20) NOT NULL,
  terms_version VARCHAR(20),
  privacy_version VARCHAR(20),
  agreed_at TIMESTAMPTZ,
  marketing_opt_in BOOLEAN NOT NULL DEFAULT FALSE,
  easy_language BOOLEAN NOT NULL DEFAULT FALSE,
  large_text BOOLEAN NOT NULL DEFAULT FALSE,
  alerts_enabled BOOLEAN NOT NULL DEFAULT TRUE,
  community_status VARCHAR(10) NOT NULL DEFAULT 'ACTIVE' CHECK (community_status IN ('ACTIVE','WARNED','RESTRICTED')),
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  UNIQUE (provider, subject_hash)
);

CREATE TABLE user_sessions (
  token_hash VARCHAR(64) PRIMARY KEY,
  user_id UUID NOT NULL REFERENCES app_users(id) ON DELETE CASCADE,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  expires_at TIMESTAMPTZ NOT NULL
);
CREATE INDEX idx_user_sessions_user ON user_sessions(user_id);

-- 로그인 시작~콜백 사이 CSRF state·PKCE verifier·nonce. 10분 뒤 버린다.
CREATE TABLE oauth_states (
  state VARCHAR(64) PRIMARY KEY,
  provider VARCHAR(10) NOT NULL,
  code_verifier VARCHAR(128),
  nonce VARCHAR(64),
  return_to VARCHAR(300),
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE user_favorites (
  user_id UUID NOT NULL REFERENCES app_users(id) ON DELETE CASCADE,
  building_id UUID NOT NULL,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  PRIMARY KEY (user_id, building_id)
);

CREATE TABLE user_compare_lists (
  id UUID PRIMARY KEY,
  user_id UUID NOT NULL REFERENCES app_users(id) ON DELETE CASCADE,
  building_ids UUID[] NOT NULL CHECK (cardinality(building_ids) BETWEEN 2 AND 3),
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- 사용자가 "이 결과 저장"을 눌렀을 때만 들어온다. 대출 계산기 입력은 여기에 오지 않는다(서버에서 거부).
CREATE TABLE user_saved_results (
  id UUID PRIMARY KEY,
  user_id UUID NOT NULL REFERENCES app_users(id) ON DELETE CASCADE,
  kind VARCHAR(10) NOT NULL CHECK (kind IN ('THEN','COMPARE')),
  title VARCHAR(100) NOT NULL,
  params_json JSONB NOT NULL,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX idx_saved_results_user ON user_saved_results(user_id, created_at DESC);
