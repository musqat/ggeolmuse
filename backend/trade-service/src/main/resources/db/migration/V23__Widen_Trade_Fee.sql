-- 큰 체결의 수수료도 담도록 체결 금액과 같은 자릿수
ALTER TABLE trades ALTER COLUMN fee TYPE DECIMAL(15,2);
