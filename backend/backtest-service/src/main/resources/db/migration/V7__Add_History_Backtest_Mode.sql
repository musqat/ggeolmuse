-- 백테스트 이력에 모드 칸(옛 이력은 비움)
ALTER TABLE backtest_history ADD COLUMN backtest_mode VARCHAR(30);
