-- 기존 행 확인(쓰기를 막지 않는 잠금)
ALTER TABLE trades VALIDATE CONSTRAINT ck_trades_quantity_positive;
ALTER TABLE trades VALIDATE CONSTRAINT ck_trades_price_non_negative;
ALTER TABLE trades VALIDATE CONSTRAINT ck_trades_fee_non_negative;
ALTER TABLE trades VALIDATE CONSTRAINT ck_trades_trade_type;
ALTER TABLE trades VALIDATE CONSTRAINT ck_trades_status;
ALTER TABLE holdings VALIDATE CONSTRAINT ck_holdings_total_quantity_non_negative;
