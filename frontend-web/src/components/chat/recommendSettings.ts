import type { BacktestHistoryMode } from '@services/api';
import type { RecommendResponse } from '@services/aiChatApi';
import { settingsFromRequest } from '../backtest/history/requestSettings';
import type { SettingsSnapshot } from '../backtest/settings/snapshot';
import { formatKrw } from '../../utils/format';

// AI 백테스트 추천 → 백테스트 화면 설정(기록 불러오기와 같은 변환, 말하지 않은 값은 화면 기본값)

const MODE_LABELS: Record<BacktestHistoryMode, string> = {
  SIMPLE: '단순',
  DCA: '적립식',
  CONDITIONAL_PURCHASE: '조건부',
  MA_CROSS: '이동평균 교차',
  MA_BAND: '이동평균 밴드',
  PORTFOLIO: '포트폴리오',
  SYMBOL_COMPARISON: '종목 비교',
  STRATEGY_COMPARISON: '전략 비교',
};

// 한 종목 모드의 금액 칸(요청 이름)
const AMOUNT_KEYS: Partial<Record<BacktestHistoryMode, string>> = {
  SIMPLE: 'investmentAmount',
  DCA: 'amountPerPurchase',
  CONDITIONAL_PURCHASE: 'amountPerPurchase',
  MA_CROSS: 'investmentAmount',
  MA_BAND: 'investmentAmount',
  STRATEGY_COMPARISON: 'investmentAmount',
};

const isMode = (mode: string | null): mode is BacktestHistoryMode => mode !== null && mode in MODE_LABELS;

// 종목마다 같은 비중(합이 100 이 되게 끝 종목이 나머지)
const equalWeights = (count: number): string[] => {
  const each = Math.floor(10000 / count) / 100;
  return Array.from({ length: count }, (_, i) => (i < count - 1 ? each : Number((100 - each * (count - 1)).toFixed(2))).toString());
};

// 기록의 요청 값과 같은 모양(없는 값은 JSON 에서 빠짐)
const requestOf = (mode: BacktestHistoryMode, rec: RecommendResponse) => {
  const base = { startDate: rec.start_date ?? undefined, endDate: rec.end_date ?? undefined };
  const amount = rec.amount ?? undefined;
  if (mode === 'PORTFOLIO') {
    const weights = equalWeights(rec.symbols.length);
    const assets = rec.symbols.map((symbol, i) => ({ symbol, weightPercent: Number(weights[i]) }));
    return { ...base, allocation: 'WEIGHT', totalAmount: amount, assets };
  }
  if (mode === 'SYMBOL_COMPARISON') return { ...base, symbols: rec.symbols, investmentAmount: amount };
  return { ...base, symbol: rec.symbols[0], [AMOUNT_KEYS[mode] ?? 'investmentAmount']: amount };
};

const isRecord = (value: unknown): value is Record<string, unknown> =>
  typeof value === 'object' && value !== null && !Array.isArray(value);

// 빈 글 · 빈 목록 칸을 빼서 화면 기본값이 남게(목록 안은 그대로)
const withoutBlanks = (value: Record<string, unknown>): Record<string, unknown> =>
  Object.fromEntries(
    Object.entries(value)
      .filter(([, v]) => v !== '' && !(Array.isArray(v) && v.length === 0))
      .map(([k, v]) => [k, isRecord(v) ? withoutBlanks(v) : v]),
  );

// 추천을 화면 설정으로(거절이거나 모르는 모드면 null)
export const settingsFromRecommendation = (rec: RecommendResponse): SettingsSnapshot | null => {
  if (!isMode(rec.mode)) return null;
  const snapshot = settingsFromRequest(rec.mode, JSON.stringify(requestOf(rec.mode, rec)));
  if (!snapshot) return null;
  const modes = withoutBlanks(snapshot.modes);
  return {
    ...snapshot,
    // 세부 설정(수수료 · 세금 · 환율)은 화면 기본값
    options: undefined,
    period: rec.start_date || rec.end_date ? withoutBlanks(snapshot.period as Record<string, unknown>) : undefined,
    modes,
  };
};

// 대화에 보이는 추천 줄(말하지 않은 값은 화면 기본값)
export const describeRecommendation = (rec: RecommendResponse): string[] => {
  const fallback = '화면 기본값';
  if (!isMode(rec.mode)) return [];
  const period = rec.start_date || rec.end_date ? `${rec.start_date ?? fallback} ~ ${rec.end_date ?? fallback}` : fallback;
  return [
    `모드: ${MODE_LABELS[rec.mode]}`,
    `종목: ${rec.symbols.length ? rec.symbols.join(', ') : fallback}`,
    `기간: ${period}`,
    `금액: ${rec.amount ? formatKrw(rec.amount) : fallback}`,
  ];
};
