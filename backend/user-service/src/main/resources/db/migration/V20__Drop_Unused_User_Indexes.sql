-- 유일 제약의 인덱스와 같거나 앞 칸이 같은 인덱스
DROP INDEX IF EXISTS idx_account_number;
DROP INDEX IF EXISTS idx_account_user_id;
DROP INDEX IF EXISTS idx_acct_hist_ref_with_details;
DROP INDEX IF EXISTS idx_email_token_valid;
DROP INDEX IF EXISTS idx_password_reset_token;
DROP INDEX IF EXISTS idx_pwd_reset_valid;

-- idx_acct_hist_type_time 과 앞 칸이 같은 거래 내역 인덱스
DROP INDEX IF EXISTS idx_acct_hist_currency;
DROP INDEX IF EXISTS ix_acct_hist_acc_time;

-- 조회가 쓰지 않는 인덱스
DROP INDEX IF EXISTS idx_users_last_login;
DROP INDEX IF EXISTS idx_users_provider;
