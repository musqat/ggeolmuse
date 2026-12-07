import type { BacktestHistoryMode } from '@services/api';
import { strategyByType, COMPARISON_STRATEGIES } from '../comparison/catalog';
import type { ComparisonStrategyType, StrategyParams } from '../comparison/types';
import { SIGNAL_INDEXES } from '../shared/signalSymbol';
import { makeSnapshot, type SettingsSnapshot } from '../settings/snapshot';
import type { BacktestMode } from '../shared/backtestDisplay';

// 기록의 요청 값(JSON) → 화면 설정, 화면이 기본값 위에 덮어씀(없는 칸은 기본값으로 남음)

type Fields = Record<string, unknown>;

const isRecord = (value: unknown): value is Fields => typeof value === 'object' && value !== null && !Array.isArray(value);

const text = (value: unknown): string => (typeof value === 'number' || typeof value === 'string' ? String(value) : '');

const num = (value: unknown): number | undefined => (typeof value === 'number' && Number.isFinite(value) ? value : undefined);

// 소수 비율 → 퍼센트 글(나눗셈 끝자리 오차를 버림, 없으면 빈 칸)
const percent = (rate: unknown): string => {
  const value = num(rate);
  return value === undefined ? '' : String(Number((value * 100).toFixed(6)));
};

// 기간(직접 고른 시작일 · 종료일)
const periodOf = (start: unknown, end: unknown) => ({ start: text(start), end: text(end), agoCount: '1', agoUnit: 'YEAR', agoOn: false });

// 세부 설정(배당 재투자 · 수수료 · 세금 · 환율)
const optionsOf = (req: Fields) => {
  const purchase = num(req.purchaseFxRate);
  const current = num(req.currentFxRate);
  return {
    periodEnd: req.periodEnd === 'SELL_AT_END' ? 'SELL_AT_END' : 'HOLD',
    reinvestDividends: req.reinvestDividends === true,
    tradingFeeRate: percent(req.tradingFeeRate) || '0',
    dividendTax: num(req.dividendTaxRate) !== 0,
    capitalGainsTax: req.capitalGainsTax !== false,
    taxSale: typeof req.taxSale === 'string' ? req.taxSale : 'NONE',
    yearEndHarvest: req.yearEndHarvest === true,
    fxMode: purchase !== undefined || current !== undefined ? 'manual' : 'auto',
    manualPurchaseFxRate: text(purchase),
    manualCurrentFxRate: text(current),
  };
};

// 금액 또는 주식 수
const amountOf = (req: Fields, amountKey: string) => {
  const shares = num(req.sharesPerPurchase);
  return shares !== undefined ? { unit: 'SHARES', shares: String(shares) } : { unit: 'AMOUNT', amount: text(req[amountKey]) };
};

// 적립식 일정(N개월마다 · 고른 첫 매수일)
const scheduleOf = (req: Fields) => {
  const interval = num(req.investmentInterval) ?? 1;
  const frequency = typeof req.frequency === 'string' ? req.frequency : 'MONTHLY';
  const cadence = frequency === 'MONTHLY' && interval > 1 ? 'MONTHS' : frequency;
  const first = text(req.firstPurchaseDate);
  return {
    cadence,
    months: interval > 1 ? String(interval) : '3',
    firstPick: first && first !== text(req.startDate) ? { date: first, start: text(req.startDate) } : { date: '', start: '' },
  };
};

// 익절 · 손절 · 트레일링 스탑 · 부분 익절
const sellOf = (req: Fields) => ({
  takeProfit: percent(req.takeProfitRate),
  stopLoss: percent(req.stopLossRate),
  trailingStop: percent(req.trailingStopRate),
  trailingSell: percent(req.trailingSellRate),
  partialTakeProfits: Array.isArray(req.partialTakeProfits)
    ? req.partialTakeProfits.filter(isRecord).map((step) => ({ gain: percent(step.gainRate), sell: percent(step.sellRate) }))
    : [],
});

// 신호 종목(지수면 고르기, 다른 종목이면 직접 적기) · 체결 시점(요청에 없으면 신호 난 날 종가)
const signalOf = (req: Fields) => {
  const signal = text(req.signalSymbol);
  const index = SIGNAL_INDEXES.find((item) => item.symbol === signal);
  return {
    signal: !signal ? 'same' : index ? index.symbol : 'other',
    signalOther: signal && !index ? signal : '',
    executionTiming: typeof req.executionTiming === 'string' ? req.executionTiming : 'SAME_DAY_CLOSE',
  };
};

const singleSnapshot = (mode: BacktestMode, req: Fields, saved: Fields): SettingsSnapshot =>
  makeSnapshot({
    mode,
    symbol: text(req.symbol),
    period: periodOf(req.startDate ?? req.purchaseDate, req.endDate ?? req.saleDate),
    options: optionsOf(req),
    modes: { [mode]: saved },
  });

// 포트폴리오 줄 하나
const rowOf = (asset: Fields, index: number) => {
  const strategy = isRecord(asset.strategy) ? asset.strategy : {};
  const type = typeof strategy.type === 'string' ? strategy.type : '';
  return {
    symbol: text(asset.symbol),
    amount: text(asset.amount),
    weight: text(asset.weightPercent),
    takeProfit: percent(asset.takeProfitRate),
    stopLoss: percent(asset.stopLossRate),
    strategy: type,
    shortWindow: text(strategy.shortWindow),
    longWindow: text(strategy.longWindow),
    bandWindow: text(strategy.bandWindow),
    upper: percent(strategy.upperRate),
    lower: percent(strategy.lowerRate),
    executionTiming: typeof strategy.executionTiming === 'string' ? strategy.executionTiming : 'SAME_DAY_CLOSE',
    taxSaleOrder: num(asset.taxSaleOrder) ?? index + 1,
  };
};

// 전략 비교 칩 하나의 칸(요청 칸 이름 → 칩 칸)
const chipParams = (type: ComparisonStrategyType, strategy: Fields): StrategyParams => {
  switch (type) {
    case 'DCA': {
      const schedule = scheduleOf(strategy);
      return {
        amountPerPurchase: text(strategy.amountPerPurchase),
        cadence: schedule.cadence,
        months: schedule.months,
        firstPurchaseDate: schedule.firstPick.date,
        firstPickedStart: schedule.firstPick.start,
      };
    }
    case 'CONDITIONAL_PURCHASE':
      return {
        amountPerPurchase: text(strategy.amountPerPurchase),
        maxPurchases: text(strategy.maxPurchases),
        dropPercentage: percent(strategy.dropPercentage),
        direction: text(strategy.direction) || 'DROP',
        takeProfit: percent(strategy.takeProfitRate),
        stopLoss: percent(strategy.stopLossRate),
      };
    case 'MA_CROSS':
      return { shortWindow: text(strategy.shortWindow), longWindow: text(strategy.longWindow) };
    case 'MA_BAND':
      return {
        bandWindow: text(strategy.bandWindow),
        upperPercent: percent(strategy.upperRate),
        lowerPercent: percent(strategy.lowerRate),
      };
    default:
      return {};
  }
};

const KNOWN_TYPES = COMPARISON_STRATEGIES.map((def) => def.type);

// 전략 비교 칩(요청 이름이 종류 그대로면 화면 이름, 칸이 빈 것은 빼서 기본값을 씀)
const chipsOf = (strategies: unknown) =>
  (Array.isArray(strategies) ? strategies : [])
    .filter(isRecord)
    .filter((strategy) => KNOWN_TYPES.includes(strategy.strategyType as ComparisonStrategyType))
    .map((strategy, index) => {
      const type = strategy.strategyType as ComparisonStrategyType;
      const name = text(strategy.name);
      const params = Object.fromEntries(Object.entries(chipParams(type, strategy)).filter(([, value]) => value !== ''));
      return { id: `c${index + 1}`, type, name: !name || name === type ? strategyByType(type).name : name, params };
    });

// 기록 한 건의 요청 값을 화면 설정으로(JSON 이 아니거나 모르는 모드면 null)
export const settingsFromRequest = (type: BacktestHistoryMode, requestParams: string): SettingsSnapshot | null => {
  let parsed: unknown;
  try {
    parsed = JSON.parse(requestParams);
  } catch {
    return null;
  }
  if (!isRecord(parsed)) return null;
  const req = parsed;
  switch (type) {
    case 'SIMPLE':
      return singleSnapshot('simple', req, amountOf(req, 'investmentAmount'));
    case 'DCA':
      return singleSnapshot('dca', req, {
        ...amountOf(req, 'amountPerPurchase'),
        budget: text(req.totalInvestmentLimit),
        ...scheduleOf(req),
      });
    case 'CONDITIONAL_PURCHASE':
      return singleSnapshot('conditional', req, {
        ...amountOf(req, 'amountPerPurchase'),
        budget: text(req.totalInvestment),
        maxPurchases: text(req.maxPurchases),
        direction: text(req.direction) || 'DROP',
        percent: percent(req.dropPercentage),
        ...sellOf(req),
      });
    case 'MA_CROSS':
      return singleSnapshot('ma-cross', req, {
        amount: text(req.investmentAmount),
        short: text(req.shortWindow),
        long: text(req.longWindow),
        ...signalOf(req),
        ...sellOf(req),
      });
    case 'MA_BAND':
      return singleSnapshot('ma-band', req, {
        amount: text(req.investmentAmount),
        window: text(req.bandWindow),
        upper: percent(req.upperRate),
        lower: percent(req.lowerRate),
        ...signalOf(req),
        ...sellOf(req),
      });
    case 'PORTFOLIO': {
      const assets = Array.isArray(req.assets) ? req.assets.filter(isRecord) : [];
      return makeSnapshot({
        mode: 'portfolio',
        symbol: text(assets[0]?.symbol),
        period: periodOf(req.startDate, req.endDate),
        options: optionsOf(req),
        modes: {
          portfolio: {
            rows: assets.map(rowOf),
            allocation: text(req.allocation) || 'AMOUNT',
            total: text(req.totalAmount),
            method: text(req.method) || 'LUMP_SUM',
            ...scheduleOf(req),
            rebalance: text(req.rebalance) || 'NONE',
            taxSale: text(req.taxSale) || 'NONE',
          },
        },
      });
    }
    case 'SYMBOL_COMPARISON': {
      const symbols = Array.isArray(req.symbols) ? req.symbols.filter((item): item is string => typeof item === 'string') : [];
      return makeSnapshot({
        mode: 'compare-symbols',
        symbol: symbols[0] ?? '',
        period: periodOf(req.startDate, req.endDate),
        options: optionsOf(req),
        modes: { 'compare-symbols': { symbols, investment: text(req.investmentAmount) } },
      });
    }
    case 'STRATEGY_COMPARISON':
      return makeSnapshot({
        mode: 'compare-strategies',
        symbol: text(req.symbol),
        period: periodOf(req.startDate, req.endDate),
        options: optionsOf(req),
        modes: { 'compare-strategies': { investment: text(req.investmentAmount), chips: chipsOf(req.strategies), openId: '' } },
      });
    default:
      return null;
  }
};
