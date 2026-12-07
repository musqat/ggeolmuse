-- 미국 국채 10년물 금리(야후 심볼, 값은 % 단위), 이미 있으면 그대로
INSERT INTO asset (symbol, name, country, currency, asset_type, active)
SELECT '^TNX', 'US 10Y Treasury Yield', 'US', 'USD', 'INDEX', true
WHERE NOT EXISTS (SELECT 1 FROM asset WHERE symbol = '^TNX');
