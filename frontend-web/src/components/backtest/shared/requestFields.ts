import { isRecord } from '../../../utils/isRecord';
import { parseLocalDate, toLocalDateString } from '../../../utils/dateUtils';
import { dayOfMonth, NO_PICK, type FirstPick } from './dcaSchedule';
import { SIGNAL_INDEXES } from './signalSymbol';

// 기록의 요청 칸 값 → 화면 칸 글

export type Fields = Record<string, unknown>;

// 저장한 모드 값(칸 이름만 맞추고 값 모양은 불러올 때 거름)
export type Saved<T> = { [K in keyof T]?: unknown };

export const text = (value: unknown): string => (typeof value === 'number' || typeof value === 'string' ? String(value) : '');

export const num = (value: unknown): number | undefined =>
  typeof value === 'number' && Number.isFinite(value) ? value : undefined;

// 소수 비율 → 퍼센트 글(나눗셈 끝자리 오차를 버림, 없으면 빈 칸)
export const percent = (rate: unknown): string => {
  const value = num(rate);
  return value === undefined ? '' : String(Number((value * 100).toFixed(6)));
};

// 금액 또는 주식 수
export const amountOf = (req: Fields, amountKey: string) => {
  const shares = num(req.sharesPerPurchase);
  return shares !== undefined ? { unit: 'SHARES', shares: String(shares) } : { unit: 'AMOUNT', amount: text(req[amountKey]) };
};

// 고른 첫 매수일(시작일과 같으면 고르지 않음), 그 달에 없어 말일로 옮긴 날이면 투자일이 있는 앞 달의 그날
const firstPickOf = (first: string, startDate: string, purchaseDay: number | undefined): FirstPick => {
  if (first && purchaseDay !== undefined && purchaseDay > dayOfMonth(first)) {
    const picked = parseLocalDate(first);
    picked.setDate(0);
    picked.setDate(purchaseDay);
    const date = toLocalDateString(picked);
    return { date, start: date };
  }
  return first && first !== startDate ? { date: first, start: startDate } : NO_PICK;
};

// 적립식 일정(N개월마다 · 고른 첫 매수일)
export const scheduleOf = (req: Fields) => {
  const interval = num(req.investmentInterval) ?? 1;
  const frequency = typeof req.frequency === 'string' ? req.frequency : 'MONTHLY';
  const cadence = frequency === 'MONTHLY' && interval > 1 ? 'MONTHS' : frequency;
  const first = text(req.firstPurchaseDate);
  return {
    cadence,
    months: interval > 1 ? String(interval) : '3',
    firstPick: firstPickOf(first, text(req.startDate), frequency === 'MONTHLY' ? num(req.purchaseDay) : undefined),
  };
};

// 트레일링 스탑 · 부분 익절
export const sellOf = (req: Fields) => ({
  trailingStop: percent(req.trailingStopRate),
  trailingSell: percent(req.trailingSellRate),
  partialTakeProfits: Array.isArray(req.partialTakeProfits)
    ? req.partialTakeProfits.filter(isRecord).map((step) => ({ gain: percent(step.gainRate), sell: percent(step.sellRate) }))
    : [],
});

// 신호 종목(지수면 고르기, 다른 종목이면 직접 적기) · 체결 시점(요청에 없으면 신호 난 날 종가)
export const signalOf = (req: Fields) => {
  const signal = text(req.signalSymbol);
  const index = SIGNAL_INDEXES.find((item) => item.symbol === signal);
  return {
    signal: !signal ? 'same' : index ? index.symbol : 'other',
    signalOther: signal && !index ? signal : '',
    executionTiming: typeof req.executionTiming === 'string' ? req.executionTiming : 'SAME_DAY_CLOSE',
  };
};
