-- 계좌 내역에 부호 있는 원화 · 달러 변화와 출처 칸, 계좌에 원장 시작 잔액 칸
ALTER TABLE account_history
  ADD COLUMN delta_krw DECIMAL(15,2) NOT NULL DEFAULT 0,
  ADD COLUMN delta_usd DECIMAL(15,2) NOT NULL DEFAULT 0,
  ADD COLUMN source_type VARCHAR(20),
  ADD COLUMN source_id VARCHAR(100);

-- 옛 행은 종류로 부호를 되살림(환전은 낸 통화 −원래 금액, 받은 통화 +받은 금액)
UPDATE account_history SET delta_krw = amount, source_type = 'DEPOSIT'
  WHERE transaction_type = 'DEPOSIT' AND currency = 'KRW';
UPDATE account_history SET delta_usd = amount, source_type = 'DEPOSIT'
  WHERE transaction_type = 'DEPOSIT' AND currency = 'USD';
UPDATE account_history SET delta_krw = -original_amount, delta_usd = amount, source_type = 'EXCHANGE'
  WHERE transaction_type = 'EXCHANGE' AND from_currency = 'KRW' AND to_currency = 'USD';
UPDATE account_history SET delta_usd = -original_amount, delta_krw = amount, source_type = 'EXCHANGE'
  WHERE transaction_type = 'EXCHANGE' AND from_currency = 'USD' AND to_currency = 'KRW';
UPDATE account_history SET delta_usd = -amount, source_type = 'TRADE' WHERE transaction_type = 'TRADE_BUY';
UPDATE account_history SET delta_usd = amount, source_type = 'TRADE' WHERE transaction_type = 'TRADE_SELL';
UPDATE account_history SET delta_usd = amount, source_type = 'DIVIDEND' WHERE transaction_type = 'DIVIDEND';
UPDATE account_history SET delta_usd = -amount, source_type = 'DIVIDEND' WHERE transaction_type = 'DIVIDEND_REVERSAL';

-- 원장 시작 잔액 = 지금 잔액 − 옛 행 변화 합(개설 초기 원화와 내역 없이 바뀐 몫)
ALTER TABLE account
  ADD COLUMN ledger_opening_krw DECIMAL(15,2) NOT NULL DEFAULT 0,
  ADD COLUMN ledger_opening_usd DECIMAL(15,2) NOT NULL DEFAULT 0;
UPDATE account a SET
  ledger_opening_krw = a.balance_krw - COALESCE((SELECT SUM(h.delta_krw) FROM account_history h WHERE h.account_id = a.id), 0),
  ledger_opening_usd = a.balance_usd - COALESCE((SELECT SUM(h.delta_usd) FROM account_history h WHERE h.account_id = a.id), 0);

-- 같은 출처(체결 등)를 두 번 반영하지 않음
CREATE UNIQUE INDEX ux_acct_hist_source ON account_history(source_type, source_id) WHERE source_id IS NOT NULL;
