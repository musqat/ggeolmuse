-- 계좌 삭제가 계좌 ID 로 체결을 찾는 인덱스
CREATE INDEX IF NOT EXISTS idx_trades_account ON trades (account_id);

-- 같은 칸의 인덱스(idx_trades_user_executed_at · 보유 고유 제약)와 겹치는 것
DROP INDEX IF EXISTS idx_trades_recent_user;
DROP INDEX IF EXISTS idx_holdings_active_account;

-- 다른 인덱스(idx_trades_fifo_validation · 보유 고유 제약)의 앞 칸과 같은 것
DROP INDEX IF EXISTS idx_trades_user_account;
DROP INDEX IF EXISTS idx_holdings_user_account;
DROP INDEX IF EXISTS idx_holdings_user_id;
