-- 이력 조회(사용자별 목록 · 사용자 삭제 · 기간 통계)가 쓰지 않는 인덱스 셋
DROP INDEX IF EXISTS idx_backtest_type_created;
DROP INDEX IF EXISTS idx_backtest_user_type;
DROP INDEX IF EXISTS idx_backtest_fx_mode;
