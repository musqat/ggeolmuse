import type { BacktestHistoryDto } from '../../../services/api';
import type { BacktestMode } from '../shared/backtestDisplay';
import type { Fields } from '../shared/requestFields';
import { MODES, modeOfHistory } from '../modes/catalog';

const OTHER_LABELS: Record<string, string> = { COMPARISON: '비교 분석', INVESTMENT_ANALYSIS: '투자 분석' };

const has = (params: Fields, ...keys: string[]) => keys.some((key) => params[key] !== undefined);

// 모드가 없는 옛 기록의 모드(요청 칸으로 봄, 모르면 undefined)
const guessMode = (type: string, params: Fields): BacktestMode | undefined => {
  if (type === 'STRATEGY_SIMULATION') {
    if (Array.isArray(params.assets)) return 'portfolio';
    if (has(params, 'bandWindow')) return 'ma-band';
    if (has(params, 'shortWindow', 'longWindow')) return 'ma-cross';
    if (has(params, 'frequency', 'monthlyAmount', 'purchaseDay')) return 'dca';
    return has(params, 'dropPercentage', 'totalInvestment') ? 'conditional' : 'simple';
  }
  if (type !== 'COMPARISON') return undefined;
  if (Array.isArray(params.symbols)) return 'compare-symbols';
  if (Array.isArray(params.strategies)) return 'compare-strategies';
  // 매수일만 있는 시뮬레이션
  return params.purchaseDate ? 'simple' : undefined;
};

// 기록 목록의 전략 타입 글
export const historyLabel = (history: Pick<BacktestHistoryDto, 'backtestType' | 'backtestMode'>, params: Fields): string => {
  const mode = modeOfHistory(history.backtestMode) ?? guessMode(history.backtestType, params);
  return mode ? MODES[mode].label : (OTHER_LABELS[history.backtestType] ?? history.backtestType);
};
