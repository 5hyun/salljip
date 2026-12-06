-- 아이디·비밀번호 로그인(LOCAL). 아이디는 평문으로 두지 않고 app_users.subject_hash(HMAC)에만 남긴다.
-- 비밀번호는 Argon2id(사용자별 salt + 서버에만 있는 pepper) 해시만 저장한다.
ALTER TABLE app_users DROP CONSTRAINT IF EXISTS app_users_provider_check;
ALTER TABLE app_users ADD CONSTRAINT app_users_provider_check CHECK (provider IN ('KAKAO','NAVER','APPLE','DEV','LOCAL'));

CREATE TABLE local_credentials (
  user_id UUID PRIMARY KEY REFERENCES app_users(id) ON DELETE CASCADE,
  password_hash VARCHAR(255) NOT NULL,
  failed_count INT NOT NULL DEFAULT 0,
  locked_until TIMESTAMPTZ,
  password_changed_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
