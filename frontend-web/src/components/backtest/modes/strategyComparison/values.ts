import { COMPARISON_STRATEGIES, MAX_COMPARISON_STRATEGIES, strategyByType } from '../../comparison/catalog';
import type { ComparisonStrategyType, StrategyParams } from '../../comparison/types';
import { percent, scheduleOf, text, type Fields, type Saved } from '../../shared/requestFields';
import { oneOf, pickValues } from '../../settings/snapshot';
import { isRecord } from '../../../../utils/isRecord';
import type { StrategyChip } from './request';

export interface StrategyComparisonSettings {
  // 전략마다 원금
  investment: string;
  chips: StrategyChip[];
  // 설정을 펼친 칩(없으면 빈 글)
  openId: string;
}

export const newChip = (id: string, type: ComparisonStrategyType, name = strategyByType(type).name): StrategyChip => ({
  id,
  type,
  name,
  params: { ...strategyByType(type).defaultParams },
});

export const DEFAULTS: StrategyComparisonSettings = {
  investment: '1000000',
  chips: [newChip('s1', 'SIMPLE'), newChip('s2', 'DCA')],
  openId: 's2',
};

const TYPES = COMPARISON_STRATEGIES.map((def) => def.type);

// 이동평균 교차 칩의 옛 이름(이동평균 · 이동평균 N)은 지금 이름으로
const chipName = (type: ComparisonStrategyType, name: string) =>
  type === 'MA_CROSS' ? name.replace(/^이동평균(?=$| \d+$)/, strategyByType(type).name) : name;

// 저장한 칩 가운데 모양이 맞는 것(값은 글자 칸만)
const savedChips = (items: unknown[]): StrategyChip[] =>
  items.flatMap((item) => {
    const chip = pickValues({ id: '', type: '', name: '' }, item);
    const type = oneOf(chip.type, TYPES, 'SIMPLE');
    if (!chip.id || !chip.name || type !== chip.type) return [];
    const raw = (item as { params?: unknown }).params;
    const entries = typeof raw === 'object' && raw !== null ? Object.entries(raw) : [];
    const params = Object.fromEntries(entries.filter((entry): entry is [string, string] => typeof entry[1] === 'string'));
    return [{ id: chip.id, type, name: chipName(type, chip.name), params }];
  });

// 저장한 칩 목록이 없으면 기본 칩
export const readSaved = (saved: unknown): StrategyComparisonSettings => {
  const next = pickValues(DEFAULTS, saved);
  const chips = next.chips === DEFAULTS.chips ? next.chips : savedChips(next.chips).slice(0, MAX_COMPARISON_STRATEGIES);
  return { ...next, chips, openId: chips.some((chip) => chip.id === next.openId) ? next.openId : '' };
};

// 전략 비교 칩 하나의 칸(요청 칸 이름 → 칩 칸, 시작일은 비교 요청의 것)
const chipParams = (type: ComparisonStrategyType, strategy: Fields, startDate: unknown): StrategyParams => {
  switch (type) {
    case 'DCA': {
      const schedule = scheduleOf({ ...strategy, startDate });
      return {
        amountPerPurchase: text(strategy.amountPerPurchase),
        cadence: schedule.cadence,
        months: schedule.months,
        firstPurchaseDate: schedule.firstPick.date,
        firstPickedStart: schedule.firstPick.start,
      };
    }
    case 'CONDITIONAL_PURCHASE':
      return {
        amountPerPurchase: text(strategy.amountPerPurchase),
        maxPurchases: text(strategy.maxPurchases),
        dropPercentage: percent(strategy.dropPercentage),
        direction: text(strategy.direction) || 'DROP',
        takeProfit: percent(strategy.takeProfitRate),
        stopLoss: percent(strategy.stopLossRate),
      };
    case 'MA_CROSS':
      return { shortWindow: text(strategy.shortWindow), longWindow: text(strategy.longWindow) };
    case 'MA_BAND':
      return {
        bandWindow: text(strategy.bandWindow),
        upperPercent: percent(strategy.upperRate),
        lowerPercent: percent(strategy.lowerRate),
      };
    default:
      return {};
  }
};

// 전략 비교 칩(요청 이름이 종류 그대로면 화면 이름, 칸이 빈 것은 빼서 기본값을 씀)
const chipsOf = (strategies: unknown, startDate: unknown) =>
  (Array.isArray(strategies) ? strategies : [])
    .filter(isRecord)
    .filter((strategy) => TYPES.includes(strategy.strategyType as ComparisonStrategyType))
    .map((strategy, index) => {
      const type = strategy.strategyType as ComparisonStrategyType;
      const name = text(strategy.name);
      const params = Object.fromEntries(Object.entries(chipParams(type, strategy, startDate)).filter(([, value]) => value !== ''));
      return { id: `c${index + 1}`, type, name: !name || name === type ? strategyByType(type).name : name, params };
    });

export const fromRequest = (req: Fields): Saved<StrategyComparisonSettings> => ({
  investment: text(req.investmentAmount),
  chips: chipsOf(req.strategies, req.startDate),
  openId: '',
});
