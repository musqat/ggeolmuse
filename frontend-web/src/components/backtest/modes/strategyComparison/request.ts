import type { StrategyComparisonRequest } from '@services/api';
import { strategyByType } from '../../comparison/catalog';
import type { ComparisonStrategyType, StrategyParams } from '../../comparison/types';
import type { RunContext } from '../types';
import { requestEnd } from '../../settings/period';
import { toOptionFields, type BacktestOptions } from '../../shared/backtestOptions';

// 전략 비교 칩 하나(같은 종류도 여럿, name 은 화면 이름)
export interface StrategyChip {
  id: string;
  type: ComparisonStrategyType;
  name: string;
  params: StrategyParams;
}

// 요청 이름: 그 종류의 첫 칩은 종류, 번호가 있는 칩은 화면 이름
export const requestName = (chip: StrategyChip) => (chip.name === strategyByType(chip.type).name ? chip.type : chip.name);

export interface StrategyComparisonValues extends BacktestOptions {
  symbol: string;
  startDate: string;
  endDate: string;
  investment: string;
  chips: StrategyChip[];
}

// 전략 비교 요청(맞지 않는 칸이 있으면 null), 금액은 전략마다 원금
export const buildStrategyComparisonRequest = (
  values: StrategyComparisonValues,
  ctx: RunContext,
): StrategyComparisonRequest | null => {
  const principal = parseFloat(values.investment);
  const endDate = requestEnd(values.startDate, values.endDate, ctx.today);
  if (values.chips.length < 2 || !(principal > 0) || !endDate) return null;

  // 칩마다 검사(없는 칸은 기본값으로 봄)
  const common = { startDate: values.startDate, endDate, investment: values.investment };
  if (values.chips.some((chip) => strategyByType(chip.type).check(chip.params, common))) return null;

  const strategies = values.chips.map((chip) => ({
    ...strategyByType(chip.type).toRequest(chip.params, common),
    name: requestName(chip),
  }));

  return {
    symbol: values.symbol,
    startDate: values.startDate,
    endDate,
    investmentAmount: principal,
    strategies,
    ...toOptionFields(values),
  };
};
