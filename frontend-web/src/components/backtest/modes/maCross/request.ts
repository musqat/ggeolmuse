import type { ExecutionTiming, MaCrossStrategyRequest } from '@services/api';
import type { RunContext } from '../types';
import { requestEnd } from '../../settings/period';
import { taxSaleFields, toOptionFields, yearEndFields, type BacktestOptions } from '../../shared/backtestOptions';
import { parseWindows } from '../../shared/maWindows';
import { toTrailingStop } from '../../shared/trailingStop';
import { toPartialTakeProfits, type TakeProfitStep } from '../../shared/partialTakeProfit';
import { executionTimingFields } from '../../shared/executionTiming';

export interface MaCrossValues extends BacktestOptions {
  startDate: string;
  endDate: string;
  investment: string;
  shortWindow: string;
  longWindow: string;
  // 따로 고른 신호 종목(매매 종목과 같으면 비움)
  signalSymbol?: string;
  // 트레일링 스탑 고점 대비 하락 % · 보유의 팔 %(비우면 끔 · 전량)
  trailingStop?: string;
  trailingSell?: string;
  // 부분 익절 단계(비우면 끔)
  partialTakeProfits?: TakeProfitStep[];
  // 비우면 다음 거래일 시가
  executionTiming?: ExecutionTiming;
}

// 이동평균 교차 요청(맞지 않는 칸이 있으면 null), 금액은 원금 · 두 기간은 늘 채움 · 신호 종목 · 다음 거래일 시가 · 트레일링 스탑 · 부분 익절은 고른 때만 · 배당 재투자는 늘 끔
export const buildMaCrossRequest = (
  values: MaCrossValues,
  symbol: string,
  ctx: RunContext,
): (MaCrossStrategyRequest & { shortWindow: number; longWindow: number }) | null => {
  const principal = parseFloat(values.investment);
  const windows = parseWindows(values.shortWindow, values.longWindow);
  const trailing = toTrailingStop(values.trailingStop ?? '', values.trailingSell ?? '');
  const partial = toPartialTakeProfits(values.partialTakeProfits ?? []);
  const endDate = requestEnd(values.startDate, values.endDate, ctx.today);
  if (!(principal > 0) || !windows || !trailing || !partial || !endDate) return null;

  return {
    symbol,
    startDate: values.startDate,
    endDate,
    investmentAmount: principal,
    ...windows,
    ...(values.signalSymbol && { signalSymbol: values.signalSymbol }),
    ...executionTimingFields(values.executionTiming),
    ...trailing,
    ...partial,
    ...toOptionFields(values),
    ...taxSaleFields(values),
    ...yearEndFields(values),
    reinvestDividends: false,
  };
};
