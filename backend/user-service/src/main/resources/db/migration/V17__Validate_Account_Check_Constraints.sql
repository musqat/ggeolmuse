-- 기존 행 확인(쓰기를 막지 않는 잠금)
ALTER TABLE account VALIDATE CONSTRAINT ck_account_balance_krw_non_negative;
ALTER TABLE account VALIDATE CONSTRAINT ck_account_commission_rate;
ALTER TABLE account VALIDATE CONSTRAINT ck_account_slippage_rate;
