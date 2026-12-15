-- 백테스트 이력에 결과 요약 칸 넷과 출처 칸(옛 이력은 비움)
ALTER TABLE backtest_history
  ADD COLUMN total_return_percent NUMERIC(14, 2),
  ADD COLUMN final_asset_krw NUMERIC(20, 2),
  ADD COLUMN cagr NUMERIC(10, 2),
  ADD COLUMN mdd NUMERIC(10, 2),
  ADD COLUMN source VARCHAR(20);
