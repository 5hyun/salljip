-- 휴대폰 본인인증(PASS 등, 포트원 경유).
-- 이름·생년월일·전화번호·성별 원본은 저장하지 않는다. 사람마다 고유한 CI는 HMAC 해시로만 두고(중복 가입 방지·비밀번호 찾기),
-- 나이는 "만 14세 이상 확인" 여부만 남긴다(14세 미만은 저장하지 않고 거절).
CREATE TABLE identity_verifications (
  user_id UUID PRIMARY KEY REFERENCES app_users(id) ON DELETE CASCADE,
  ci_hash VARCHAR(64) NOT NULL UNIQUE,
  over_14 BOOLEAN NOT NULL,
  provider VARCHAR(20) NOT NULL DEFAULT 'PORTONE',
  verified_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- 서버가 발급한 인증 요청 번호. 남의 인증 결과를 가져다 쓰지 못하게 요청자·용도에 묶고, 한 번만 쓴다. 30분 뒤 버린다.
CREATE TABLE identity_verification_requests (
  id VARCHAR(80) PRIMARY KEY,
  user_id UUID REFERENCES app_users(id) ON DELETE CASCADE,
  purpose VARCHAR(10) NOT NULL CHECK (purpose IN ('SIGNUP','RESET')),
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  used_at TIMESTAMPTZ
);
CREATE INDEX idx_idv_requests_created ON identity_verification_requests(created_at);
