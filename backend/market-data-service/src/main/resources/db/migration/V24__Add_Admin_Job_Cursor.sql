-- 종목을 나눠 발행하는 작업이 마지막으로 발행한 종목(빈 문자열이면 처음부터, NULL 이면 끝남)
ALTER TABLE admin_job_run ADD COLUMN cursor_symbol VARCHAR(16);
