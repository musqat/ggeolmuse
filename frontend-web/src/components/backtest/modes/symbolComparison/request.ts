import type { SymbolComparisonRequest } from '@services/api';
import type { RunContext } from '../types';
import { requestEnd } from '../../settings/period';
import { toOptionFields, type BacktestOptions } from '../../shared/backtestOptions';

export interface SymbolComparisonValues extends BacktestOptions {
  symbols: string[];
  purchaseDate: string;
  saleDate: string;
  investment: string;
}

// 종목 비교 요청(맞지 않는 칸이 있으면 null)
export const buildSymbolComparisonRequest = (
  values: SymbolComparisonValues,
  ctx: RunContext,
): SymbolComparisonRequest | null => {
  const investment = parseFloat(values.investment);
  const endDate = requestEnd(values.purchaseDate, values.saleDate, ctx.today);
  if (values.symbols.length < 2 || !(investment > 0) || !endDate) return null;

  return {
    symbols: values.symbols,
    startDate: values.purchaseDate,
    endDate,
    investmentAmount: investment,
    ...toOptionFields(values),
  };
};
