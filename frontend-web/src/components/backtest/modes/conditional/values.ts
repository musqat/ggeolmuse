import type { PriceDirection } from '@services/api';
import { AMOUNT_UNITS, type AmountUnitValues } from '../../shared/amountUnit';
import { toDirection } from '../../shared/priceDirection';
import { amountOf, percent, sellOf, text, type Fields, type Saved } from '../../shared/requestFields';
import { SELL_RULE_DEFAULTS, savedSellRules, type SellRuleValues } from '../../shared/ruleValues';
import { oneOf, pickValues } from '../../settings/snapshot';

export interface ConditionalSettings extends AmountUnitValues, SellRuleValues {
  // 회당 금액
  amount: string;
  // 예산 · 최대 횟수(비우면 제한 없음)
  budget: string;
  maxPurchases: string;
  direction: PriceDirection;
  // 전날보다 내리거나 오른 비율(%)
  percent: string;
  // 익절 · 손절(비우면 안 함)
  takeProfit: string;
  stopLoss: string;
}

export const DEFAULTS: ConditionalSettings = {
  amount: '100000',
  unit: 'AMOUNT',
  shares: '1',
  budget: '1000000',
  maxPurchases: '',
  direction: 'DROP',
  percent: '5',
  takeProfit: '',
  stopLoss: '',
  ...SELL_RULE_DEFAULTS,
};

export const readSaved = (saved: unknown): ConditionalSettings => {
  const next = pickValues(DEFAULTS, saved);
  return {
    ...next,
    ...savedSellRules(saved),
    unit: oneOf(next.unit, AMOUNT_UNITS, DEFAULTS.unit),
    direction: toDirection(next.direction),
  };
};

export const fromRequest = (req: Fields): Saved<ConditionalSettings> => ({
  ...amountOf(req, 'amountPerPurchase'),
  budget: text(req.totalInvestment),
  maxPurchases: text(req.maxPurchases),
  direction: text(req.direction) || 'DROP',
  percent: percent(req.dropPercentage),
  takeProfit: percent(req.takeProfitRate),
  stopLoss: percent(req.stopLossRate),
  ...sellOf(req),
});
