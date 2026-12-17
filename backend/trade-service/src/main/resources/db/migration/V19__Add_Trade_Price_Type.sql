-- 체결가를 정한 방식(옛 체결은 비움)
ALTER TABLE trades ADD COLUMN price_type VARCHAR(10);
ALTER TABLE trades ADD CONSTRAINT ck_trades_price_type
  CHECK (price_type IN ('OPEN', 'CLOSE', 'HIGH', 'LOW', 'MANUAL'));
