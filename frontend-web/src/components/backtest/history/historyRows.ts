import type { BacktestHistoryDto } from '../../../services/api';
import { formatKrw, NO_VALUE } from '../../../utils/format';
import { EXECUTION_LABELS } from '../shared/executionTiming';

// 기록 목록 정렬 기준(최근 · 수익률 높은 순 · 낙폭 얕은 순)
export type HistorySort = 'recent' | 'return' | 'mdd';

// 서버 기록 번호, 없으면 이 기기 기록 번호
export const historyKey = (history: BacktestHistoryDto) => String(history.id ?? history.backtestId);

// 기준대로 정렬한 새 목록(값이 없는 기록은 끝, 같으면 최근 것 먼저)
export const sortHistory = (rows: BacktestHistoryDto[], by: HistorySort): BacktestHistoryDto[] => {
  const recent = (a: BacktestHistoryDto, b: BacktestHistoryDto) => b.createdAt.localeCompare(a.createdAt);
  if (by === 'recent') return [...rows].sort(recent);
  const value = (row: BacktestHistoryDto) => (by === 'return' ? row.totalReturnPercent : row.mdd);
  const byValue = (a: BacktestHistoryDto, b: BacktestHistoryDto) => {
    const x = value(a);
    const y = value(b);
    if(x == null && y == null) return recent(a,b);
    if(x == null) return 1;
    if(y == null) return -1;
    return y - x || recent(a,b);
  }

  return [...rows].sort(byValue);
};

// 설정 한 칸의 두 값(이름은 화면 칸 이름, 모르는 칸은 요청 이름 그대로)
export type SettingDiff = { key: string; label: string; left: string; right: string };

// 요청 칸 이름 → 화면 칸 이름
const SETTING_LABELS: Record<string, string> = {
  symbol: '종목',
  symbols: '종목',
  assets: '종목 구성',
  strategies: '전략',
  startDate: '시작일',
  endDate: '종료일',
  purchaseDate: '매수일',
  saleDate: '매도일',
  investmentAmount: '원금',
  amountPerPurchase: '회당 금액',
  sharesPerPurchase: '회당 주식 수',
  totalInvestment: '예산',
  totalInvestmentLimit: '예산',
  totalAmount: '총액',
  allocation: '배분 방식',
  method: '매수 방식',
  frequency: '주기',
  investmentInterval: '몇 개월마다',
  purchaseDay: '투자일',
  firstPurchaseDate: '첫 매수일',
  direction: '방향',
  dropPercentage: '하락 · 상승률',
  maxPurchases: '최대 매수 횟수',
  takeProfitRate: '익절',
  stopLossRate: '손절',
  shortWindow: '짧은 기간',
  longWindow: '긴 기간',
  bandWindow: '평균 기간',
  upperRate: '위 선 비율',
  lowerRate: '아래 선 비율',
  signalSymbol: '신호 종목',
  executionTiming: '체결 시점',
  trailingStopRate: '고점 대비 하락',
  trailingSellRate: '하락 때 팔 비율',
  partialTakeProfits: '부분 익절',
  rebalance: '리밸런싱',
  taxSale: '세금 낼 때 팔기',
  yearEndHarvest: '연말마다 공제 채우기',
  capitalGainsTax: '양도세',
  dividendTaxRate: '배당세율',
  reinvestDividends: '배당 재투자',
  tradingFeeRate: '수수료율',
  slippageRate: '슬리피지율',
  periodEnd: '기간 끝',
  purchaseFxRate: '매수 환율',
  currentFxRate: '평가 환율',
};

const show = (value: unknown) =>
  value === undefined || value === null ? NO_VALUE : typeof value === 'object' ? JSON.stringify(value) : String(value);

// 원 단위로 보일 금액 칸 · 백분율로 보일 비율 칸(요청 값은 0.1 = 10%)
const AMOUNT_KEYS = new Set(['investmentAmount', 'amountPerPurchase', 'totalInvestment', 'totalInvestmentLimit', 'totalAmount']);
const RATE_KEYS = new Set([
  'dropPercentage', 'takeProfitRate', 'stopLossRate', 'trailingStopRate', 'trailingSellRate', 'upperRate', 'lowerRate',
  'dividendTaxRate', 'tradingFeeRate', 'slippageRate',
]);

// 칸 값의 화면 표기(체결 시점은 이름, 금액은 원, 비율은 백분율, 그 밖은 그대로)
const display = (key: string, value: unknown) => {
  if (key === 'executionTiming' && (value === 'NEXT_DAY_OPEN' || value === 'SAME_DAY_CLOSE')) return EXECUTION_LABELS[value];
  if (typeof value === 'number' && AMOUNT_KEYS.has(key)) return formatKrw(value);
  if (typeof value === 'number' && RATE_KEYS.has(key)) return `${Number((value * 100).toFixed(4))}%`;
  return show(value);
};

const parse = (json: string): Record<string, unknown> => {
  try {
    const value: unknown = JSON.parse(json);
    return typeof value === 'object' && value !== null && !Array.isArray(value) ? (value as Record<string, unknown>) : {};
  } catch {
    return {};
  }
};

// 두 요청 JSON 에서 값이 다른 칸과 화면 표기(왼쪽에 먼저 나온 차례, 그다음 오른쪽에만 있는 칸, 주인 칸은 뺌)
export const settingDiff = (leftJson: string, rightJson: string): SettingDiff[] => {
  const left = parse(leftJson);
  const right = parse(rightJson);
  const keys = [...new Set([...Object.keys(left), ...Object.keys(right)])];
  return keys
    .filter((key) => key !== 'userId' && show(left[key]) !== show(right[key]))
    .map((key) => ({ key, label: SETTING_LABELS[key] ?? key, left: display(key, left[key]), right: display(key, right[key]) }));
};
