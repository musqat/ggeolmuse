import type { ConditionalStrategyRequest, PriceDirection } from '@services/api';
import type { RunContext } from '../types';
import { requestEnd } from '../../settings/period';
import { taxSaleFields, toOptionFields, yearEndFields, type BacktestOptions } from '../../shared/backtestOptions';
import { hasSellRates, toSellRates } from '../../shared/sellRates';
import { hasTrailingStop, toTrailingStop } from '../../shared/trailingStop';
import { hasPartialTakeProfits, toPartialTakeProfits, type TakeProfitStep } from '../../shared/partialTakeProfit';
import { parseShares, type AmountUnitValues } from '../../shared/amountUnit';

export interface ConditionalValues extends BacktestOptions, AmountUnitValues {
  startDate: string;
  endDate: string;
  amountPerPurchase: string;
  totalInvestment: string;
  maxPurchases: string;
  direction: PriceDirection;
  dropPercentage: string;
  takeProfit: string;
  stopLoss: string;
  // 트레일링 스탑 고점 대비 하락 % · 보유의 팔 %(비우면 끔 · 전량)
  trailingStop?: string;
  trailingSell?: string;
  // 부분 익절 단계(비우면 끔)
  partialTakeProfits?: TakeProfitStep[];
}

// 빈 칸은 undefined, 아니면 숫자(못 읽으면 NaN)
const optionalNumber = (value: string) => (value.trim() === '' ? undefined : Number(value));

// 조건부 매수 요청(맞지 않는 칸이 있으면 null)
export const buildConditionalRequest = (
  values: ConditionalValues,
  symbol: string,
  ctx: RunContext,
): ConditionalStrategyRequest | null => {
  const drop = parseFloat(values.dropPercentage);
  const perPurchase = parseFloat(values.amountPerPurchase);
  const shares = parseShares(values.shares);
  const byShares = values.unit === 'SHARES';
  const budget = optionalNumber(values.totalInvestment);
  const maxCount = optionalNumber(values.maxPurchases);

  if (byShares ? shares === undefined : !(perPurchase > 0)) return null;
  if (budget !== undefined && !(budget > 0)) return null;
  if (!byShares && budget !== undefined && perPurchase > budget) return null;
  if (maxCount !== undefined && !(Number.isInteger(maxCount) && maxCount > 0)) return null;
  if (!(drop > 0 && drop <= 100)) return null;

  const sell = toSellRates(values.takeProfit, values.stopLoss);
  const trailing = toTrailingStop(values.trailingStop ?? '', values.trailingSell ?? '');
  const partial = toPartialTakeProfits(values.partialTakeProfits ?? []);
  if (!sell || !trailing || !partial) return null;

  const endDate = requestEnd(values.startDate, values.endDate, ctx.today);
  if (!endDate) return null;

  const request: ConditionalStrategyRequest = {
    symbol,
    startDate: values.startDate,
    endDate,
    direction: values.direction,
    dropPercentage: drop / 100,
    ...(byShares ? { sharesPerPurchase: shares } : { amountPerPurchase: perPurchase }),
    ...(budget !== undefined && { totalInvestment: budget }),
    ...(maxCount !== undefined && { maxPurchases: maxCount }),
    ...toOptionFields(values),
    ...taxSaleFields(values),
    ...yearEndFields(values),
    ...sell,
    ...trailing,
    ...partial,
  };
  // 익절 · 손절 · 트레일링 스탑 · 부분 익절은 배당 재투자와 함께 못 씀
  if (
    hasSellRates(values.takeProfit, values.stopLoss) ||
    hasTrailingStop(values.trailingStop) ||
    hasPartialTakeProfits(values.partialTakeProfits)
  ) {
    request.reinvestDividends = false;
  }
  return request;
};
