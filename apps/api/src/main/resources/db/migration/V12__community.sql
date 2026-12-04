-- 커뮤니티. 단지 인증은 "어느 단지·언제"만 남기고 서류 파일은 검토 즉시 지운다. 동·호수는 받지도 저장하지도 않는다.
CREATE TABLE complex_verifications (
  id UUID PRIMARY KEY,
  user_id UUID REFERENCES app_users(id) ON DELETE CASCADE,
  building_id UUID NOT NULL,
  status VARCHAR(10) NOT NULL CHECK (status IN ('PENDING','APPROVED','REJECTED')),
  file_name VARCHAR(80),
  reviewed_at TIMESTAMPTZ,
  reject_reason VARCHAR(200),
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
-- 계정당 인증된 단지 1곳
CREATE UNIQUE INDEX uq_verified_complex ON complex_verifications(user_id) WHERE status = 'APPROVED';
CREATE UNIQUE INDEX uq_pending_complex ON complex_verifications(user_id) WHERE status = 'PENDING';

ALTER TABLE app_users ADD COLUMN show_complex_badge BOOLEAN NOT NULL DEFAULT TRUE;

CREATE TABLE community_posts (
  id UUID PRIMARY KEY,
  board VARCHAR(10) NOT NULL CHECK (board IN ('ALL','COMPLEX')),
  building_id UUID,
  category VARCHAR(10) NOT NULL,
  author_id UUID REFERENCES app_users(id) ON DELETE SET NULL,
  author_nickname VARCHAR(20) NOT NULL,
  author_badge_building_id UUID,
  title VARCHAR(80) NOT NULL,
  body TEXT NOT NULL,
  status VARCHAR(10) NOT NULL DEFAULT 'VISIBLE' CHECK (status IN ('VISIBLE','HIDDEN','DELETED')),
  hidden_reason VARCHAR(20),
  like_count INTEGER NOT NULL DEFAULT 0,
  comment_count INTEGER NOT NULL DEFAULT 0,
  report_count INTEGER NOT NULL DEFAULT 0,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX idx_posts_board ON community_posts(board, building_id, created_at DESC);
CREATE INDEX idx_posts_badge ON community_posts(author_badge_building_id, created_at DESC);

CREATE TABLE community_comments (
  id UUID PRIMARY KEY,
  post_id UUID NOT NULL REFERENCES community_posts(id) ON DELETE CASCADE,
  parent_id UUID REFERENCES community_comments(id) ON DELETE CASCADE,
  author_id UUID REFERENCES app_users(id) ON DELETE SET NULL,
  author_nickname VARCHAR(20) NOT NULL,
  body VARCHAR(1000) NOT NULL,
  status VARCHAR(10) NOT NULL DEFAULT 'VISIBLE' CHECK (status IN ('VISIBLE','HIDDEN','DELETED')),
  hidden_reason VARCHAR(20),
  report_count INTEGER NOT NULL DEFAULT 0,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX idx_comments_post ON community_comments(post_id, created_at);

CREATE TABLE community_likes (
  post_id UUID NOT NULL REFERENCES community_posts(id) ON DELETE CASCADE,
  user_id UUID NOT NULL REFERENCES app_users(id) ON DELETE CASCADE,
  PRIMARY KEY (post_id, user_id)
);

CREATE TABLE community_reports (
  id UUID PRIMARY KEY,
  target_type VARCHAR(10) NOT NULL CHECK (target_type IN ('POST','COMMENT')),
  target_id UUID NOT NULL,
  reporter_id UUID REFERENCES app_users(id) ON DELETE SET NULL,
  reason VARCHAR(20) NOT NULL,
  automatic BOOLEAN NOT NULL DEFAULT FALSE,
  resolved_at TIMESTAMPTZ,
  resolution VARCHAR(20),
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX uq_report_once ON community_reports(target_type, target_id, reporter_id) WHERE reporter_id IS NOT NULL;

-- 고정글: 광고(1개) / 운영 공지. 광고는 생활 제휴 분류만 허용(분양·매물·중개사 거부는 서버 코드에서).
CREATE TABLE community_pins (
  id UUID PRIMARY KEY,
  kind VARCHAR(10) NOT NULL CHECK (kind IN ('AD','NOTICE')),
  board VARCHAR(10) NOT NULL CHECK (board IN ('ALL','COMPLEX')),
  region_code VARCHAR(10),
  ad_category VARCHAR(20),
  advertiser VARCHAR(60),
  title VARCHAR(80) NOT NULL,
  body VARCHAR(1000) NOT NULL,
  link_url VARCHAR(300),
  active BOOLEAN NOT NULL DEFAULT TRUE,
  starts_on DATE,
  ends_on DATE,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE community_sanctions (
  id UUID PRIMARY KEY,
  user_id UUID REFERENCES app_users(id) ON DELETE SET NULL,
  action VARCHAR(10) NOT NULL CHECK (action IN ('WARN','RESTRICT','BAN')),
  reason VARCHAR(200) NOT NULL,
  admin VARCHAR(60) NOT NULL,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
