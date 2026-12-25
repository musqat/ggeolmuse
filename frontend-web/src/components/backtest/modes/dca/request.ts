import type { DcaStrategyRequest } from '@services/api';
import type { RunContext } from '../types';
import { requestEnd } from '../../settings/period';
import { toOptionFields, yearEndFields, type BacktestOptions } from '../../shared/backtestOptions';
import { parseShares, type AmountUnitValues } from '../../shared/amountUnit';
import { dayOfMonth, parseMonths, resolveFirstPurchase, scheduleFields, type DcaCadence } from '../../shared/dcaSchedule';

export interface DcaValues extends BacktestOptions, AmountUnitValues {
  startDate: string;
  endDate: string;
  amountPerPurchase: string;
  cadence: DcaCadence;
  // N개월마다의 개월 수
  months: string;
  // 고른 첫 매수일과 고를 때의 시작일(비면 시작일을 따라감)
  firstPurchaseDate: string;
  firstPickedStart: string;
  // 주식 수 단위의 예산(비면 제한 없음)
  budget: string;
}

// 적립식 요청(맞지 않는 칸이 있으면 null), 매달 투자일은 고른 첫 매수일(비우면 시작일)의 며칠
export const buildDcaRequest = (
  values: DcaValues,
  symbol: string,
  ctx: RunContext,
): DcaStrategyRequest | null => {
  const amount = parseFloat(values.amountPerPurchase);
  const shares = parseShares(values.shares);
  const months = values.cadence === 'MONTHS' ? parseMonths(values.months) : 1;
  const byShares = values.unit === 'SHARES';
  const budget = byShares && values.budget.trim() ? parseFloat(values.budget) : undefined;

  if (byShares ? shares === undefined : !(amount > 0)) return null;
  if (months === undefined) return null;
  if (budget !== undefined && !(budget > 0)) return null;

  const endDate = requestEnd(values.startDate, values.endDate, ctx.today);
  if (!endDate) return null;
  const picked = values.firstPurchaseDate;
  const first = resolveFirstPurchase(values.startDate, values.cadence, { date: picked, start: values.firstPickedStart });
  if (first > endDate) return null;

  return {
    symbol,
    startDate: values.startDate,
    endDate,
    ...(byShares ? { sharesPerPurchase: shares } : { amountPerPurchase: amount }),
    ...scheduleFields({
      cadence: values.cadence,
      months,
      firstPurchaseDate: first,
      monthDay: picked ? dayOfMonth(picked) : undefined,
      startDate: values.startDate,
      endDate,
    }),
    ...(budget !== undefined && { totalInvestmentLimit: budget }),
    ...toOptionFields(values),
    ...yearEndFields(values),
  };
};
