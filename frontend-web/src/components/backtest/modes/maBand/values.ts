import { MA_BAND } from '../../shared/maBand';
import { percent, sellOf, signalOf, text, type Fields, type Saved } from '../../shared/requestFields';
import {
  SELL_RULE_DEFAULTS,
  SIGNAL_RULE_DEFAULTS,
  savedSellRules,
  savedSignalRules,
  type SellRuleValues,
  type SignalRuleValues,
} from '../../shared/ruleValues';
import { pickValues } from '../../settings/snapshot';

export interface MaBandSettings extends SignalRuleValues, SellRuleValues {
  // 원금
  amount: string;
  // 평균 기간(일) · 위 · 아래 비율(%)
  window: string;
  upper: string;
  lower: string;
}

export const DEFAULTS: MaBandSettings = {
  amount: '1000000',
  window: MA_BAND.window,
  upper: MA_BAND.upper,
  lower: MA_BAND.lower,
  ...SIGNAL_RULE_DEFAULTS,
  ...SELL_RULE_DEFAULTS,
};

export const readSaved = (saved: unknown): MaBandSettings => ({
  ...pickValues(DEFAULTS, saved),
  ...savedSignalRules(saved),
  ...savedSellRules(saved),
});

export const fromRequest = (req: Fields): Saved<MaBandSettings> => ({
  amount: text(req.investmentAmount),
  window: text(req.bandWindow),
  upper: percent(req.upperRate),
  lower: percent(req.lowerRate),
  ...signalOf(req),
  ...sellOf(req),
});
