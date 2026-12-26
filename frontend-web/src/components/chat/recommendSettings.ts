import type { BacktestHistoryMode } from '@services/api';
import type { RecommendResponse } from '@services/aiChatApi';
import { settingsFromRequest } from '../backtest/modes/settingsFromRequest';
import { historyModeLabel, modeOfHistory } from '../backtest/modes/catalog';
import type { SettingsSnapshot } from '../backtest/settings/snapshot';
import { formatKrw } from '../../utils/format';
import { DEFAULTS as SIMPLE } from '../backtest/modes/simple/values';
import { DEFAULTS as DCA } from '../backtest/modes/dca/values';
import { DEFAULTS as CONDITIONAL } from '../backtest/modes/conditional/values';
import { DEFAULTS as MA_CROSS } from '../backtest/modes/maCross/values';
import { DEFAULTS as MA_BAND } from '../backtest/modes/maBand/values';
import { DEFAULTS as PORTFOLIO } from '../backtest/modes/portfolio/values';
import { DEFAULTS as SYMBOL_COMPARISON } from '../backtest/modes/symbolComparison/values';
import { DEFAULTS as STRATEGY_COMPARISON } from '../backtest/modes/strategyComparison/values';
import { SIGNAL_RULE_DEFAULTS } from '../backtest/shared/ruleValues';
import { isRecord } from '../../utils/isRecord';

// AI 백테스트 추천 → 백테스트 화면 설정(기록 불러오기와 같은 변환, 말하지 않은 값은 화면 기본값)

// 한 종목 모드의 금액 칸(요청 이름)
const AMOUNT_KEYS: Partial<Record<BacktestHistoryMode, string>> = {
  SIMPLE: 'investmentAmount',
  DCA: 'amountPerPurchase',
  CONDITIONAL_PURCHASE: 'amountPerPurchase',
  MA_CROSS: 'investmentAmount',
  MA_BAND: 'investmentAmount',
  STRATEGY_COMPARISON: 'investmentAmount',
};

const isMode = (mode: string | null): mode is BacktestHistoryMode => modeOfHistory(mode) !== undefined;

// 종목마다 같은 비중(합이 100 이 되게 끝 종목이 나머지)
const equalWeights = (count: number): string[] => {
  const each = Math.floor(10000 / count) / 100;
  return Array.from({ length: count }, (_, i) => (i < count - 1 ? each : Number((100 - each * (count - 1)).toFixed(2))).toString());
};

// 회당 금액이 조건부 기본 예산을 넘으면 회당 금액의 10배(기본 예산도 회당 금액의 10배)
const budgetFor = (amount?: number) => (amount && amount > Number(CONDITIONAL.budget) ? amount * 10 : undefined);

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
  const conditional = mode === 'CONDITIONAL_PURCHASE';
  const direction = conditional ? rec.direction ?? undefined : undefined;
  return {
    ...base,
    symbol: rec.symbols[0],
    [AMOUNT_KEYS[mode] ?? 'investmentAmount']: amount,
    ...rec.options,
    direction,
    totalInvestment: conditional ? budgetFor(amount) : undefined,
    executionTiming: SIGNAL_RULE_DEFAULTS.executionTiming,
  };
};

// 빈 글 · 빈 목록 칸을 빼서 화면 기본값이 남게(목록 안은 그대로)
const withoutBlanks = (value: Record<string, unknown>): Record<string, unknown> =>
  Object.fromEntries(
    Object.entries(value)
      .filter(([, v]) => v !== '' && !(Array.isArray(v) && v.length === 0))
      .map(([k, v]) => [k, isRecord(v) ? withoutBlanks(v) : v]),
  );

// 추천한 기간(시작일이 없으면 끝 날짜부터 1년 전, 둘 다 없으면 화면 기본값)
const periodOf = (rec: RecommendResponse, period: unknown) => {
  if (rec.start_date) return withoutBlanks(period as Record<string, unknown>);
  return rec.end_date ? { end: rec.end_date, agoOn: true } : undefined;
};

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
    period: periodOf(rec, snapshot.period),
    modes,
  };
};

// 모드마다 백테스트 화면의 기본 금액(적립식 · 조건부는 한 번 살 때)
const DEFAULT_AMOUNTS: Record<BacktestHistoryMode, string> = {
  SIMPLE: SIMPLE.amount,
  DCA: DCA.amount,
  CONDITIONAL_PURCHASE: CONDITIONAL.amount,
  MA_CROSS: MA_CROSS.amount,
  MA_BAND: MA_BAND.amount,
  PORTFOLIO: PORTFOLIO.total,
  SYMBOL_COMPARISON: SYMBOL_COMPARISON.investment,
  STRATEGY_COMPARISON: STRATEGY_COMPARISON.investment,
};

const DEFAULT_MARK = ' (기본값)';

// 비율 → 퍼센트 글(0.1 → 10%)
const percentText = (rate: number): string => `${Number((rate * 100).toFixed(2))}%`;

// 전략 칸 이름과 보이는 값(이동평균 짝은 한 줄로)
const optionTexts = (options: Record<string, number>): [string, string][] => {
  const texts: [string, string][] = [];
  if (options.shortWindow && options.longWindow) texts.push(['이동평균', `${options.shortWindow}일 · ${options.longWindow}일`]);
  if (options.bandWindow) texts.push(['밴드 기간', `${options.bandWindow}일`]);
  if (options.dropPercentage) texts.push(['하락률', percentText(options.dropPercentage)]);
  if (options.stopLossRate) texts.push(['손절', percentText(options.stopLossRate)]);
  if (options.takeProfitRate) texts.push(['익절', percentText(options.takeProfitRate)]);
  return texts;
};

const periodText = (start: string | null, end: string | null): string => {
  if (start && end) return `${start} ~ ${end}`;
  if (start) return `${start} ~ 오늘`;
  if (end) return `${end} 까지 1년${DEFAULT_MARK}`;
  return `최근 1년${DEFAULT_MARK}`;
};

// 대화에 보이는 추천 줄(종목은 사용자가 말한 것, 말하지 않은 기간 · 금액 · 조건은 백테스트 화면 기본값을 실제 값으로)
export const describeRecommendation = (rec: RecommendResponse): string[] => {
  if (!isMode(rec.mode)) return [];
  const lines = [
    `모드: ${historyModeLabel(rec.mode)}`,
    `종목: ${rec.symbols.join(', ')}`,
    `기간: ${periodText(rec.start_date, rec.end_date)}`,
    `금액: ${rec.amount ? formatKrw(rec.amount) : formatKrw(Number(DEFAULT_AMOUNTS[rec.mode])) + DEFAULT_MARK}`,
  ];
  const { dropPercentage, ...rest } = rec.options ?? {};
  if (rec.mode === 'CONDITIONAL_PURCHASE') {
    const word = (rec.direction ?? CONDITIONAL.direction) === 'DROP' ? '떨어질' : '오를';
    lines.push(dropPercentage
      ? `조건: ${percentText(dropPercentage)} ${word} 때마다`
      : `조건: ${CONDITIONAL.percent}% ${word} 때마다${DEFAULT_MARK}`);
  }
  lines.push(...optionTexts(rest).map(([label, value]) => `${label}: ${value}`));
  const dropped = optionTexts(rec.dropped ?? {});
  if (dropped.length > 0) {
    const values = dropped.map(([label, value]) => `${label} ${value}`).join(' · ');
    lines.push(`넣지 못한 값: ${values} (${historyModeLabel(rec.mode)} 모드에 칸이 없어요)`);
  }
  return lines;
};
