-- 1달러 아래 평균 매수가가 센트에서 잘리지 않는 소수 6자리(정수는 13자리)
ALTER TABLE holdings ALTER COLUMN avg_purchase_price TYPE DECIMAL(19,6);
