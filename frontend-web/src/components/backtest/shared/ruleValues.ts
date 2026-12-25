import type { ExecutionTiming } from '@services/api';
import { oneOf, pickValues } from '../settings/snapshot';
import { EXECUTION_TIMINGS } from './executionTiming';
import { savedSteps, type TakeProfitStep } from './partialTakeProfit';
import { SIGNAL_CHOICES, type SignalChoice } from './signalSymbol';

// 조건부 · 이동평균 · 밴드 모드의 매도 규칙 칸
export interface SellRuleValues {
  // 트레일링 스탑 고점 대비 하락 % · 보유의 팔 %(비우면 끔 · 전량)
  trailingStop: string;
  trailingSell: string;
  // 부분 익절 단계(비우면 끔)
  partialTakeProfits: TakeProfitStep[];
}

export const SELL_RULE_DEFAULTS: SellRuleValues = { trailingStop: '', trailingSell: '', partialTakeProfits: [] };

export const savedSellRules = (saved: unknown): SellRuleValues => ({
  ...pickValues(SELL_RULE_DEFAULTS, saved),
  partialTakeProfits: savedSteps(saved),
});

// 이동평균 · 밴드 모드의 신호 칸
export interface SignalRuleValues {
  signal: SignalChoice;
  // 직접 적은 신호 종목
  signalOther: string;
  executionTiming: ExecutionTiming;
}

export const SIGNAL_RULE_DEFAULTS: SignalRuleValues = {
  signal: 'same',
  signalOther: '',
  executionTiming: 'NEXT_DAY_OPEN',
};

export const savedSignalRules = (saved: unknown): SignalRuleValues => {
  const next = pickValues(SIGNAL_RULE_DEFAULTS, saved);
  return {
    signal: oneOf(next.signal, SIGNAL_CHOICES, SIGNAL_RULE_DEFAULTS.signal),
    signalOther: next.signalOther,
    executionTiming: oneOf(next.executionTiming, EXECUTION_TIMINGS, SIGNAL_RULE_DEFAULTS.executionTiming),
  };
};
