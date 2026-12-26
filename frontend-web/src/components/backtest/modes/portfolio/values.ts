import type { PortfolioAllocation, PortfolioMethod, PortfolioRebalance, PortfolioTaxSale } from '@services/api';
import { NO_PICK, toCadence, type DcaCadence, type FirstPick } from '../../shared/dcaSchedule';
import { FIRST_AMOUNT, savedRows, type PortfolioRow } from '../../shared/portfolioRows';
import { num, percent, scheduleOf, text, type Fields, type Saved } from '../../shared/requestFields';
import { PORTFOLIO_TAX_SALES } from '../../shared/taxSale';
import { oneOf, pickValues } from '../../settings/snapshot';
import { isRecord } from '../../../../utils/isRecord';

const ALLOCATIONS: readonly PortfolioAllocation[] = ['AMOUNT', 'WEIGHT'];
const METHODS: readonly PortfolioMethod[] = ['LUMP_SUM', 'DCA'];
const REBALANCES: readonly PortfolioRebalance[] = ['NONE', 'YEARLY', 'QUARTERLY', 'MONTHLY'];

export interface PortfolioSettings {
  // 고친 줄(비면 보던 종목 한 줄)
  rows: PortfolioRow[];
  allocation: PortfolioAllocation;
  // 비율 방식의 총액(적립식 줄 몫은 회당)
  total: string;
  method: PortfolioMethod;
  cadence: DcaCadence;
  // N개월마다의 개월 수
  months: string;
  firstPick: FirstPick;
  rebalance: PortfolioRebalance;
  // 양도세 낼 현금이 모자랄 때 파는 방식
  taxSale: PortfolioTaxSale;
}

export const DEFAULTS: PortfolioSettings = {
  rows: [],
  allocation: 'AMOUNT',
  total: FIRST_AMOUNT,
  method: 'LUMP_SUM',
  cadence: 'MONTHLY',
  months: '3',
  firstPick: NO_PICK,
  rebalance: 'NONE',
  taxSale: 'NONE',
};

export const readSaved = (saved: unknown): PortfolioSettings => {
  const next = pickValues(DEFAULTS, saved);
  return {
    ...next,
    rows: savedRows(next.rows),
    allocation: oneOf(next.allocation, ALLOCATIONS, DEFAULTS.allocation),
    method: oneOf(next.method, METHODS, DEFAULTS.method),
    cadence: toCadence(next.cadence),
    rebalance: oneOf(next.rebalance, REBALANCES, DEFAULTS.rebalance),
    taxSale: oneOf(next.taxSale, PORTFOLIO_TAX_SALES, DEFAULTS.taxSale),
  };
};

// 포트폴리오 줄 하나
const rowOf = (asset: Fields, index: number): Saved<PortfolioRow> => {
  const strategy = isRecord(asset.strategy) ? asset.strategy : {};
  const type = typeof strategy.type === 'string' ? strategy.type : '';
  return {
    symbol: text(asset.symbol),
    amount: text(asset.amount),
    weight: text(asset.weightPercent),
    takeProfit: percent(asset.takeProfitRate),
    stopLoss: percent(asset.stopLossRate),
    strategy: type,
    // 이동평균 · 밴드 값이 없으면 화면 기본값
    shortWindow: text(strategy.shortWindow) || undefined,
    longWindow: text(strategy.longWindow) || undefined,
    bandWindow: text(strategy.bandWindow) || undefined,
    upper: percent(strategy.upperRate) || undefined,
    lower: percent(strategy.lowerRate) || undefined,
    // 체결 시점이 없는 옛 이동평균 · 밴드 기록은 신호 난 날 종가
    executionTiming: strategy.executionTiming ?? (type === 'MA_CROSS' || type === 'MA_BAND' ? 'SAME_DAY_CLOSE' : undefined),
    taxSaleOrder: num(asset.taxSaleOrder) ?? index + 1,
  };
};

export const fromRequest = (req: Fields): Saved<PortfolioSettings> => ({
  rows: Array.isArray(req.assets) ? req.assets.filter(isRecord).map(rowOf) : [],
  allocation: text(req.allocation) || 'AMOUNT',
  total: text(req.totalAmount),
  method: text(req.method) || 'LUMP_SUM',
  ...scheduleOf(req),
  rebalance: text(req.rebalance) || 'NONE',
  taxSale: text(req.taxSale) || 'NONE',
});
