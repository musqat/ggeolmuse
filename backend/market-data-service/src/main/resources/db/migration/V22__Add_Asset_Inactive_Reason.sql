-- 비활성 까닭(상장폐지 · 관리자 삭제 · 이름 규칙 · 거래량 규칙), 활성이면 NULL
ALTER TABLE asset ADD COLUMN inactive_reason VARCHAR(16);

-- 지금 있는 비활성 종목은 남은 칸으로 추정(관리자 삭제는 상장폐지와 값이 같아 상장폐지로 채움)
UPDATE asset SET inactive_reason = 'DELISTED' WHERE active = FALSE AND delisted_date IS NOT NULL;
UPDATE asset SET inactive_reason = 'LOW_VOLUME' WHERE active = FALSE AND delisted_date IS NULL AND asset_type = 'ETF';
UPDATE asset SET inactive_reason = 'NAME_RULE' WHERE active = FALSE AND inactive_reason IS NULL;
