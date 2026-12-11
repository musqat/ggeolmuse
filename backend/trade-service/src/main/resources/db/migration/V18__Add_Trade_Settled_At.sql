-- 정산 확인 시각
ALTER TABLE trades ADD COLUMN settled_at TIMESTAMP;

-- 옛 완료 체결은 다시 보내지 않게 채움
UPDATE trades SET settled_at = COALESCE(event_published_at, executed_at) WHERE status = 'COMPLETED';

-- 정산 확인 없는 완료 매도 조회용
CREATE INDEX IF NOT EXISTS idx_trades_unsettled_sell ON trades (event_published_at)
  WHERE trade_type = 'SELL' AND status = 'COMPLETED' AND settled_at IS NULL;
