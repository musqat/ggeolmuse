-- 체결 · 보유 값 범위 검사(새 행부터, 기존 행 확인은 다음 마이그레이션)
ALTER TABLE trades ADD CONSTRAINT ck_trades_quantity_positive CHECK (quantity > 0) NOT VALID;
ALTER TABLE trades ADD CONSTRAINT ck_trades_price_non_negative CHECK (price >= 0) NOT VALID;
ALTER TABLE trades ADD CONSTRAINT ck_trades_fee_non_negative CHECK (fee >= 0) NOT VALID;
ALTER TABLE trades ADD CONSTRAINT ck_trades_trade_type CHECK (trade_type IN ('BUY', 'SELL')) NOT VALID;
ALTER TABLE trades ADD CONSTRAINT ck_trades_status CHECK (status IN ('PENDING', 'COMPLETED', 'CANCELLED')) NOT VALID;
ALTER TABLE holdings ADD CONSTRAINT ck_holdings_total_quantity_non_negative CHECK (total_quantity >= 0) NOT VALID;
