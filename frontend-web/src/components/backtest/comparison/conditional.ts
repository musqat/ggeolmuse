import { ConditionalFields } from './fields/ConditionalFields';
import type { ComparisonCommon, ComparisonStrategyDef, StrategyParams } from './types';
import { DIRECTIONS, toDirection } from '../shared/priceDirection';
import { hasSellRates, toSellRates } from '../shared/sellRates';
import { formatNumber, formatReadableWon } from '../../../utils/format';
import { MAX_PURCHASES } from '../settings/checks';
import { sellText } from '../settings/summary';
import { affordableRounds, conditionalLoad, conditionalRoundIssue } from '../shared/roundLimit';

const name = '조건부 매수';

const DEFAULTS: StrategyParams = { amountPerPurchase: '100000', maxPurchases: '', dropPercentage: '5', direction: 'DROP' };

// 기본값을 채운 칩 값(최대 횟수는 비우면 원금 한도까지)
const read = (params: StrategyParams) => {
  const p = { ...DEFAULTS, ...params };
  const max = (p.maxPurchases ?? '').trim();
  return {
    p,
    direction: toDirection(p.direction),
    amount: parseFloat(p.amountPerPurchase),
    max: max === '' ? undefined : Number(max),
    drop: parseFloat(p.dropPercentage),
  };
};

// 회차 상한에 쓸 기간 · 최대 횟수 · 원금으로 살 수 있는 회차 · 매도 규칙
const plan = (params: StrategyParams, common: ComparisonCommon) => {
  const { p, amount, max } = read(params);
  return {
    start: common.startDate,
    end: common.endDate,
    max,
    affordable: affordableRounds(common.investment, amount),
    sells: hasSellRates(p.takeProfit, p.stopLoss),
  };
};

export const conditionalStrategy: ComparisonStrategyDef = {
  type: 'CONDITIONAL_PURCHASE',
  name,
  defaultParams: DEFAULTS,
  check: (params, common) => {
    const { p, direction, amount, max, drop } = read(params);
    if (!(amount > 0)) return '올바른 회당 금액을 입력해주세요.';
    if (amount > parseFloat(common.investment)) return '회당 금액이 원금보다 큽니다.';
    if (max !== undefined && !(Number.isInteger(max) && max > 0)) {
      return '최대 횟수는 비우거나 1 이상의 정수로 입력해주세요.';
    }
    if (max !== undefined && max > MAX_PURCHASES) return `최대 횟수는 ${formatNumber(MAX_PURCHASES)} 이하로 입력해주세요.`;
    if (!(drop > 0 && drop <= 100)) return `${DIRECTIONS[direction].rate}은 0~100 사이여야 합니다.`;
    if (!toSellRates(p.takeProfit, undefined)) return '익절 비율은 0보다 커야 합니다.';
    if (!toSellRates(undefined, p.stopLoss)) return '손절 비율은 0보다 크고 100보다 작아야 합니다.';
    return conditionalRoundIssue(plan(params, common));
  },
  load: (params, common) => conditionalLoad(plan(params, common)),
  toRequest: (params) => {
    const { p, direction, amount, max, drop } = read(params);
    return {
      strategyType: 'CONDITIONAL_PURCHASE',
      name: 'CONDITIONAL_PURCHASE',
      amountPerPurchase: amount,
      direction,
      dropPercentage: drop / 100,
      ...(max !== undefined && { maxPurchases: max }),
      ...toSellRates(p.takeProfit, p.stopLoss),
    };
  },
  // 횟수는 원금 ÷ 회당 금액과 최대 횟수 가운데 작은 쪽
  summary: (params, common) => {
    const { p, direction, amount, max, drop } = read(params);
    const cap = Math.floor(parseFloat(common.investment) / amount);
    const parts = [
      `전날보다 ${drop}% ${DIRECTIONS[direction].verb} 때마다 ${formatReadableWon(amount)}`,
      max !== undefined && max < cap ? `최대 ${max}회` : `원금으로 최대 ${cap}회`,
      sellText(p.takeProfit ?? '', p.stopLoss ?? ''),
    ];
    return { text: parts.filter(Boolean).join(' · ') };
  },
  Fields: ConditionalFields,
};
