-- 체결 조회가 쓰지 않거나 idx_trades_fifo_validation 과 앞 칸이 같은 인덱스
DROP INDEX IF EXISTS idx_trades_user_trade_date;
DROP INDEX IF EXISTS idx_trades_type_lookup;
DROP INDEX IF EXISTS idx_trades_recent_symbol;

-- 보유 조회가 쓰지 않는 인덱스
DROP INDEX IF EXISTS idx_holdings_user_symbol;
DROP INDEX IF EXISTS idx_holdings_active_portfolio;
DROP INDEX IF EXISTS idx_holdings_active_symbol;
DROP INDEX IF EXISTS idx_holdings_dividend_calc;
DROP INDEX IF EXISTS idx_holdings_pending_dividend;
