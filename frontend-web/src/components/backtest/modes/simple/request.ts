import type { SimulationRequest } from '@services/api';
import type { RunContext } from '../types';
import { simpleAmountIssue } from '../../settings/checks';
import { requestEnd } from '../../settings/period';
import { toOptionFields, yearEndFields, type BacktestOptions } from '../../shared/backtestOptions';
import { parseShares, type AmountUnitValues } from '../../shared/amountUnit';

export interface SimpleValues extends BacktestOptions, AmountUnitValues {
  purchaseDate: string;
  saleDate: string;
  initialInvestment: string;
}

// 단순 매수 요청(맞지 않는 칸이 있으면 null)
export const buildSimpleRequest = (
  values: SimpleValues,
  symbol: string,
  ctx: RunContext,
): SimulationRequest | null => {
  const investment = parseFloat(values.initialInvestment);
  const shares = parseShares(values.shares);
  const byShares = values.unit === 'SHARES';
  const check = { byShares, amount: values.initialInvestment, shares: values.shares, label: '' };
  if (simpleAmountIssue(check)) return null;
  const saleDate = requestEnd(values.purchaseDate, values.saleDate, ctx.today);
  if (!saleDate) return null;

  return {
    symbol,
    purchaseDate: values.purchaseDate,
    saleDate,
    ...(byShares ? { sharesPerPurchase: shares } : { investmentAmount: investment }),
    ...toOptionFields(values),
    ...yearEndFields(values),
  };
};
