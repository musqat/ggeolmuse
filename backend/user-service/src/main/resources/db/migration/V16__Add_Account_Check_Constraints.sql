-- 계좌 값 범위 검사(새 행부터, 기존 행 확인은 다음 마이그레이션, 달러 잔액은 배당 반환으로 음수가 될 수 있어 뺌)
ALTER TABLE account ADD CONSTRAINT ck_account_balance_krw_non_negative CHECK (balance_krw >= 0) NOT VALID;
ALTER TABLE account ADD CONSTRAINT ck_account_commission_rate CHECK (commission_rate >= 0 AND commission_rate < 1) NOT VALID;
ALTER TABLE account ADD CONSTRAINT ck_account_slippage_rate CHECK (slippage_rate >= 0 AND slippage_rate < 1) NOT VALID;
