-- 관심 지역 새 실거래 알림(앱 안 알림만. 이메일·푸시 없음)
CREATE TABLE alert_subscriptions (
  id UUID PRIMARY KEY,
  user_id UUID NOT NULL REFERENCES app_users(id) ON DELETE CASCADE,
  region_code VARCHAR(10) NOT NULL,
  trade_type VARCHAR(10) NOT NULL DEFAULT 'SALE' CHECK (trade_type IN ('SALE','JEONSE')),
  area_min NUMERIC(8,2),
  area_max NUMERIC(8,2),
  last_checked_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  UNIQUE (user_id, region_code, trade_type)
);

CREATE TABLE user_notifications (
  id UUID PRIMARY KEY,
  user_id UUID NOT NULL REFERENCES app_users(id) ON DELETE CASCADE,
  subscription_id UUID REFERENCES alert_subscriptions(id) ON DELETE CASCADE,
  title VARCHAR(120) NOT NULL,
  link VARCHAR(300) NOT NULL,
  trade_count INTEGER NOT NULL,
  read_at TIMESTAMPTZ,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX idx_notifications_user ON user_notifications(user_id, created_at DESC);
