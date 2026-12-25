import { useRef, useState } from 'react';
import { backtestApi } from '@services/api';
import { StrategyComparisonForm } from '../../forms/StrategyComparisonForm';
import { StrategyComparisonResult } from '../../results/StrategyComparisonResult';
import { COMPARISON_STRATEGIES, MAX_COMPARISON_STRATEGIES, strategyByType } from '../../comparison/catalog';
import type { ComparisonStrategyType } from '../../comparison/types';
import { type ModeController, type SharedModeProps, withSource } from '../types';
import { commonFields } from '../commonFields';
import { buildStrategyComparisonRequest, type StrategyChip } from './request';
import { hasSellRates } from '../../shared/sellRates';
import { amountIssue, countErrors, type FieldMessage } from '../../settings/checks';
import { oneOf, pickValues } from '../../settings/snapshot';
import type { SummaryLine } from '../../settings/SettingsSummary';
import { formatReadableWon } from '../../../../utils/format';
import { comparisonRoundIssue } from '../../shared/roundLimit';

const LABEL = '전략마다 원금';

const newChip = (id: string, type: ComparisonStrategyType, name = strategyByType(type).name): StrategyChip => ({
  id,
  type,
  name,
  params: { ...strategyByType(type).defaultParams },
});

// 같은 종류가 있으면 가장 큰 번호 다음(지웠다 더해도 이름 안 겹침)
const nextName = (chips: StrategyChip[], type: ComparisonStrategyType) => {
  const base = strategyByType(type).name;
  const numbers = chips
    .filter((chip) => chip.type === type)
    .map((chip) => (chip.name === base ? 1 : Number(chip.name.slice(base.length + 1)) || 1));
  return numbers.length ? `${base} ${Math.max(...numbers) + 1}` : base;
};

const defaultChips = () => [newChip('s1', 'SIMPLE'), newChip('s2', 'DCA')];
export const DEFAULTS = { investment: '1000000', chips: [] as unknown[], openId: 's2' };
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

// 칩 id(s1, s2 …)의 다음 번호
const nextNumber = (chips: StrategyChip[]) => Math.max(0, ...chips.map((chip) => Number(chip.id.slice(1)) || 0)) + 1;

export const useStrategyComparisonMode = (shared: SharedModeProps): ModeController => {
  const { symbol, period, options } = shared;
  const [investment, setInvestment] = useState(DEFAULTS.investment);
  const [chips, setChips] = useState<StrategyChip[]>(defaultChips);
  const [openId, setOpenId] = useState<string | null>(DEFAULTS.openId);
  const nextId = useRef(3);
  const { end, symbolField, periodField, symbolMessage, periodMessage } = commonFields(shared);
  const common = { startDate: period.start, endDate: end, investment };

  // 칩마다 기본값을 채운 값 · 검사 · 요약 줄
  const views = chips.map((chip) => {
    const def = strategyByType(chip.type);
    const params = { ...def.defaultParams, ...chip.params };
    const error = def.check(params, common);
    const summary = error ? null : def.summary(params, common);
    const line: SummaryLine = summary
      ? { text: `${chip.name}: ${summary.text}`, tone: summary.short ? 'warning' : 'normal' }
      : { text: `${chip.name}: ${error}`, tone: 'error' };
    return { chip, def, params, error, short: !!summary?.short, line };
  });
  const badCount = views.filter((view) => view.error).length;
  // 칩 회차 합 상한(고칠 칩이 없을 때만)
  const roundIssue =
    chips.length >= 2 && badCount === 0
      ? comparisonRoundIssue(views.reduce((sum, view) => sum + (view.def.load?.(view.params, common) ?? 0), 0))
      : null;
  const chipsMessage: FieldMessage | null =
    chips.length < 2
      ? { kind: 'error', text: '전략을 둘 이상' }
      : badCount > 0
        ? { kind: 'error', text: `고칠 칩 ${badCount}개(! 표시)는 눌러서 고치기` }
        : roundIssue
          ? { kind: 'error', text: roundIssue }
          : views.some((view) => view.short)
          ? { kind: 'warning', text: '점선 칩은 원금이 회차보다 모자라 뒤 회차를 못 삼' }
          : null;
  const amountMessage = amountIssue({ byShares: false, amount: investment, shares: '', label: LABEL });
  const open = views.find((view) => view.chip.id === openId);
  const conditionalSells = views.some(
    (view) => view.chip.type === 'CONDITIONAL_PURCHASE' && hasSellRates(view.params.takeProfit, view.params.stopLoss),
  );
  const has = (type: ComparisonStrategyType) => chips.some((chip) => chip.type === type);
  // 재투자하지 않는 칩 안내
  const noReinvest = [
    conditionalSells && '익절 · 손절이 있는 조건부 매수',
    has('MA_CROSS') && '이동평균 교차',
    has('MA_BAND') && '밴드',
  ].filter((name): name is string => Boolean(name));
  const reinvestNote = noReinvest.length
    ? `${noReinvest.join(' · ')}는 재투자 안 함`
    : undefined;

  // 설정할 칸이 있는 칩만 더하면서 엶
  const addChip = (type: ComparisonStrategyType) => {
    if (chips.length >= MAX_COMPARISON_STRATEGIES) return;
    const id = `s${nextId.current++}`;
    setChips([...chips, newChip(id, type, nextName(chips, type))]);
    if (strategyByType(type).Fields) setOpenId(id);
  };

  // 열린 칩을 빼면 그 자리의 칩을 엶
  const removeChip = (id: string) => {
    const index = chips.findIndex((chip) => chip.id === id);
    const rest = chips.filter((chip) => chip.id !== id);
    setChips(rest);
    if (openId === id) setOpenId(rest[Math.min(index, rest.length - 1)]?.id ?? null);
  };

  const changeParam = (id: string, key: string, value: string) =>
    setChips((prev) => prev.map((chip) => (chip.id === id ? { ...chip, params: { ...chip.params, [key]: value } } : chip)));

  const OpenFields = open?.def.Fields;

  return {
    id: 'compare-strategies',
    label: '전략 비교',
    description: '한 종목에 여러 방식의 결과 비교',
    showsChartLink: false,
    form: (
      <StrategyComparisonForm
        symbol={symbolField}
        period={periodField}
        amount={{ label: LABEL, amount: investment, onAmountChange: setInvestment, message: amountMessage }}
        chips={views.map(({ chip, error, short }) => ({ id: chip.id, type: chip.type, name: chip.name, error, short }))}
        openId={openId}
        onOpen={setOpenId}
        onRemove={removeChip}
        onAdd={addChip}
        chipsMessage={chipsMessage}
        panel={
          open &&
          OpenFields && (
            <OpenFields
              key={open.chip.id}
              name={open.chip.name}
              params={open.params}
              onChange={(key, value) => changeParam(open.chip.id, key, value)}
              common={common}
            />
          )
        }
      />
    ),
    summary: {
      subject: symbol,
      how: `전략마다 원금 ${formatReadableWon(parseFloat(investment))}`,
      lines: views.map((view) => view.line),
    },
    errorCount:
      countErrors([symbolMessage, periodMessage, amountMessage]) + (chips.length < 2 ? 1 : 0) + badCount + (roundIssue ? 1 : 0),
    reinvestNote,
    saved: { investment, chips, openId },
    load: (saved) => {
      const next = pickValues(DEFAULTS, saved);
      // 저장한 칩 목록이 없으면 기본 칩
      const restored = next.chips === DEFAULTS.chips ? defaultChips() : savedChips(next.chips).slice(0, MAX_COMPARISON_STRATEGIES);
      setInvestment(next.investment);
      setChips(restored);
      setOpenId(restored.some((chip) => chip.id === next.openId) ? next.openId : null);
      nextId.current = nextNumber(restored);
    },
    prepare: (ctx) => {
      const built = buildStrategyComparisonRequest(
        {
          symbol,
          startDate: period.start,
          endDate: period.end,
          investment,
          chips: views.map((view) => ({ ...view.chip, params: view.params })),
          ...options.values,
        },
        ctx,
      );
      if ('error' in built) return built;
      const { request } = built;
      return {
        execute: async (source) => ({
          ...(await backtestApi.compareStrategies(withSource(request, source))).data,
          mode: 'compare-strategies' as const,
        }),
        mode: 'compare-strategies',
        historyType: 'COMPARISON',
        params: request,
        fxMode: options.values.fxMode,
        failureMessage: '전략 비교 실행에 실패했습니다.',
      };
    },
    renderResult: (result) =>
      result.mode === 'compare-strategies' ? <StrategyComparisonResult result={result} /> : null,
  };
};
