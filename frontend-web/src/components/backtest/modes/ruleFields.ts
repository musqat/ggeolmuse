import { partialTakeProfitIssues, signalIssue, trailingIssues } from '../settings/checks';
import { executionText, partialTakeProfitText, trailingText } from '../settings/summary';
import type { ExecutionTimingFieldProps } from '../settings/ExecutionTimingField';
import type { PartialTakeProfitFieldProps } from '../settings/PartialTakeProfitField';
import type { SignalSymbolFieldProps } from '../settings/SignalSymbolField';
import type { TrailingStopFieldProps } from '../settings/TrailingStopField';
import type { AmountUnitState, AmountUnitValues } from '../shared/amountUnit';
import { hasPartialTakeProfits } from '../shared/partialTakeProfit';
import type { SellRuleValues, SignalRuleValues } from '../shared/ruleValues';
import { signalSymbolOf } from '../shared/signalSymbol';
import { hasTrailingStop } from '../shared/trailingStop';
import type { ModeValues } from './useModeValues';

// 모드 값에서 여러 모드가 같이 쓰는 칸의 화면 값 · 오류 · 요약 글

type State<T> = Pick<ModeValues<T>, 'values' | 'on'>;

// 금액 · 주식 수 단위
export const amountUnitOf = ({ values, on }: State<AmountUnitValues>): AmountUnitState => ({
  unit: values.unit,
  setUnit: on('unit'),
  shares: values.shares,
  setShares: on('shares'),
});

// 트레일링 스탑 · 부분 익절
export const sellRulesFieldOf = ({ values, on }: State<SellRuleValues>) => {
  const { trailingStop: stop, trailingSell: sell, partialTakeProfits: steps } = values;
  const trailingMessages = trailingIssues(stop, sell);
  const stepMessages = partialTakeProfitIssues(steps);
  const trailing: TrailingStopFieldProps = {
    stop,
    onStopChange: on('trailingStop'),
    sell,
    onSellChange: on('trailingSell'),
    messages: trailingMessages,
  };
  const partial: PartialTakeProfitFieldProps = {
    steps,
    onStepsChange: on('partialTakeProfits'),
    messages: stepMessages,
  };

  return {
    trailing,
    partial,
    // 부분 익절은 단계마다 앞 칸 오류 하나
    messages: [trailingMessages.stop, trailingMessages.sell, ...stepMessages.map((step) => step.gain ?? step.sell)],
    active: hasTrailingStop(stop) || hasPartialTakeProfits(steps),
    texts: { trailing: trailingText(stop, sell), partial: partialTakeProfitText(steps) },
  };
};

// 신호 종목 · 체결 시점(symbol 은 매매 종목)
export const signalRulesFieldOf = (
  { values, on }: State<SignalRuleValues>,
  symbol: string,
  supportedSymbols: string[],
) => {
  const message = signalIssue(values.signal, values.signalOther, supportedSymbols);
  const signal: SignalSymbolFieldProps = {
    choice: values.signal,
    onChoiceChange: on('signal'),
    other: values.signalOther,
    onOtherChange: on('signalOther'),
    supportedSymbols,
    message,
  };
  const execution: ExecutionTimingFieldProps = { value: values.executionTiming, onChange: on('executionTiming') };

  return {
    signal,
    execution,
    message,
    // 요청에 싣는 신호 종목
    signalSymbol: signalSymbolOf(values.signal, values.signalOther, symbol),
    executionText: executionText(values.executionTiming),
  };
};
