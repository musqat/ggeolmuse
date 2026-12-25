import type { BacktestHistoryMode } from '@services/api';
import type { BacktestMode } from '../shared/backtestDisplay';

// 화면 모드마다 이름과 기록에 남기는 모드
export const MODES: Record<BacktestMode, { label: string; historyMode: BacktestHistoryMode }> = {
  simple: { label: '단순', historyMode: 'SIMPLE' },
  dca: { label: '적립식', historyMode: 'DCA' },
  conditional: { label: '조건부', historyMode: 'CONDITIONAL_PURCHASE' },
  'ma-cross': { label: '이동평균 교차', historyMode: 'MA_CROSS' },
  'ma-band': { label: '이동평균 밴드', historyMode: 'MA_BAND' },
  portfolio: { label: '포트폴리오', historyMode: 'PORTFOLIO' },
  'compare-symbols': { label: '종목 비교', historyMode: 'SYMBOL_COMPARISON' },
  'compare-strategies': { label: '전략 비교', historyMode: 'STRATEGY_COMPARISON' },
};

// 기록에 남긴 모드의 화면 모드(모르는 모드면 undefined)
export const modeOfHistory = (historyMode?: string | null): BacktestMode | undefined =>
  (Object.keys(MODES) as BacktestMode[]).find((mode) => MODES[mode].historyMode === historyMode);

// 기록에 남긴 모드의 이름(모르는 모드면 그대로)
export const historyModeLabel = (historyMode: string): string => {
  const mode = modeOfHistory(historyMode);
  return mode ? MODES[mode].label : historyMode;
};
