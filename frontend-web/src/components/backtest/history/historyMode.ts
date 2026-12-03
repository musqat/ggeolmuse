import type { BacktestHistoryMode } from '../../../services/api';
import type { BacktestMode } from '../shared/backtestDisplay';

// 화면 모드마다 기록에 남기는 모드
export const HISTORY_MODE_OF: Record<BacktestMode, BacktestHistoryMode> = {
  simple: 'SIMPLE',
  dca: 'DCA',
  conditional: 'CONDITIONAL_PURCHASE',
  'ma-cross': 'MA_CROSS',
  'ma-band': 'MA_BAND',
  portfolio: 'PORTFOLIO',
  'compare-symbols': 'SYMBOL_COMPARISON',
  'compare-strategies': 'STRATEGY_COMPARISON',
};

// 기록 모드의 전략 타입 칸 글
export const HISTORY_MODE_LABEL: Record<BacktestHistoryMode, string> = {
  SIMPLE: '단순',
  DCA: '적립식',
  CONDITIONAL_PURCHASE: '조건부 매수',
  MA_CROSS: '이동평균 교차',
  MA_BAND: '이동평균 밴드',
  PORTFOLIO: '포트폴리오',
  SYMBOL_COMPARISON: '종목 비교',
  STRATEGY_COMPARISON: '전략 비교',
};
