-- 배당 금액으로 찾는 조회가 없고 앞 열이 유니크 · 내림차순 인덱스와 겹치는 봉의 배당 인덱스 삭제
DROP INDEX IF EXISTS idx_candle_dividend_lookup;
