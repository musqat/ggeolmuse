-- 조회에 쓰이지 않는 종목 필터 · 시가총액 인덱스(목록은 상장 여부 · 상장 여부 + 시가총액 인덱스로 찾음)
DROP INDEX IF EXISTS idx_asset_country;
DROP INDEX IF EXISTS idx_asset_currency;
DROP INDEX IF EXISTS idx_asset_type;
DROP INDEX IF EXISTS idx_asset_filters;
DROP INDEX IF EXISTS idx_asset_active_filters;
DROP INDEX IF EXISTS idx_asset_market_cap;

-- (date, currency_pair) 인덱스와 앞 열이 같은 환율 날짜 인덱스
DROP INDEX IF EXISTS idx_fx_rate_date;

-- 배당락일만으로 찾는 조회가 없는 배당 인덱스(종목 + 배당락일은 유니크 제약)
DROP INDEX IF EXISTS idx_dividend_ex_date;
