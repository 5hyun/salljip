-- 보증금 없는 순수 월세(보증금 0원)도 실거래로 받는다. 매매·전세는 여전히 0보다 커야 한다.
ALTER TABLE trades DROP CONSTRAINT IF EXISTS trades_price_krw_check;
ALTER TABLE trades ADD CONSTRAINT trades_price_krw_check
  CHECK (price_krw > 0 OR (trade_type = 'MONTHLY' AND price_krw = 0 AND monthly_rent_krw > 0));
