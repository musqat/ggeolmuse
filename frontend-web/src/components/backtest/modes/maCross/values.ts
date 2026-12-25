import { MA_WINDOWS } from '../../shared/maWindows';
import { sellOf, signalOf, text, type Fields, type Saved } from '../../shared/requestFields';
import {
  SELL_RULE_DEFAULTS,
  SIGNAL_RULE_DEFAULTS,
  savedSellRules,
  savedSignalRules,
  type SellRuleValues,
  type SignalRuleValues,
} from '../../shared/ruleValues';
import { pickValues } from '../../settings/snapshot';

export interface MaCrossSettings extends SignalRuleValues, SellRuleValues {
  // 원금
  amount: string;
  // 이동평균 짧은 · 긴 기간(일)
  short: string;
  long: string;
}

export const DEFAULTS: MaCrossSettings = {
  amount: '1000000',
  short: MA_WINDOWS.short,
  long: MA_WINDOWS.long,
  ...SIGNAL_RULE_DEFAULTS,
  ...SELL_RULE_DEFAULTS,
};

export const readSaved = (saved: unknown): MaCrossSettings => ({
  ...pickValues(DEFAULTS, saved),
  ...savedSignalRules(saved),
  ...savedSellRules(saved),
});

export const fromRequest = (req: Fields): Saved<MaCrossSettings> => ({
  amount: text(req.investmentAmount),
  short: text(req.shortWindow),
  long: text(req.longWindow),
  ...signalOf(req),
  ...sellOf(req),
});
