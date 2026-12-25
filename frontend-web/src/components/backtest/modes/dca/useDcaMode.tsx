import { useState } from 'react';
import { backtestApi } from '@services/api';
import { DCAStrategyForm } from '../../forms/DCAStrategyForm';
import { DcaConditionalResult } from '../../results/DcaConditionalResult';
import type { ModeController, SharedModeProps } from '../types';
import { commonFields } from '../commonFields';
import { strategyRun } from '../strategyRun';
import { buildDcaRequest } from './request';
import {
  cadenceText,
  countRounds,
  dayOfMonth,
  parseMonths,
  resolveFirstPurchase,
  type DcaCadence,
  type FirstPick,
} from '../../shared/dcaSchedule';
import { AMOUNT_UNITS, useAmountUnit, useRoundCost } from '../../shared/amountUnit';
import { amountIssue, budgetIssue, countErrors, firstIssue, monthsIssue, roundsIssue } from '../../settings/checks';
import { dcaRoundIssue } from '../../shared/roundLimit';
import { dcaHow } from '../../settings/summary';
import { oneOf, pickValues } from '../../settings/snapshot';

const LABEL = '회당 금액';
const NO_PICK: FirstPick = { date: '', start: '' };
const CADENCES: readonly DcaCadence[] = ['DAILY', 'WEEKLY', 'MONTHLY', 'MONTHS'];
export const DEFAULTS = {
  amount: '100000',
  unit: 'AMOUNT',
  shares: '1',
  budget: '',
  cadence: 'MONTHLY',
  months: '3',
  firstPick: NO_PICK,
};

export const useDcaMode = (shared: SharedModeProps): ModeController => {
  const { symbol, period, options } = shared;
  const [amountPerPurchase, setAmountPerPurchase] = useState(DEFAULTS.amount);
  const amountUnit = useAmountUnit();
  // 주식 수 단위의 예산(비우면 제한 없음)
  const [budget, setBudget] = useState(DEFAULTS.budget);
  const [cadence, setCadence] = useState<DcaCadence>('MONTHLY');
  const [months, setMonths] = useState(DEFAULTS.months);
  const [firstPick, setFirstPick] = useState<FirstPick>(NO_PICK);
  const first = resolveFirstPurchase(period.start, cadence, firstPick) || period.start;
  const { end, symbolField, periodField, symbolMessage, periodMessage } = commonFields(shared, { from: first });

  const byShares = amountUnit.unit === 'SHARES';
  const { perRound, defaultFx } = useRoundCost({
    symbol,
    startDate: period.start,
    unit: amountUnit.unit,
    shares: amountUnit.shares,
    amount: amountPerPurchase,
    options: options.values,
  });
  // 고른 날의 며칠(그 달에 없어 말일로 옮겨도 그대로)
  const monthDay = firstPick.date ? dayOfMonth(firstPick.date) : undefined;
  const rounds = countRounds(cadence, parseMonths(months) ?? 1, first, end, monthDay);

  const amountMessage = amountIssue({ byShares, amount: amountPerPurchase, shares: amountUnit.shares, label: LABEL });
  const budgetMessage = byShares ? budgetIssue({ budget, perRound, byShares }) : null;
  // 개월 수가 맞으면 회차 상한
  const cadenceMessage =
    monthsIssue(cadence, months) ??
    roundsIssue(dcaRoundIssue({ cadence, months: parseMonths(months) ?? 1, first, end, monthDay }));
  const firstMessage = firstIssue({ first, end, cadence, monthDay: monthDay ?? dayOfMonth(first) });

  return {
    id: 'dca',
    label: '적립식',
    description: '정한 주기마다 같은 금액으로 매수',
    showsChartLink: true,
    form: (
      <DCAStrategyForm
        symbol={symbolField}
        period={periodField}
        amount={{
          label: LABEL,
          sharesLabel: '회당 주식 수',
          amount: amountPerPurchase,
          onAmountChange: setAmountPerPurchase,
          amountUnit,
          perRound: byShares ? perRound : undefined,
          defaultFx,
          message: amountMessage,
        }}
        budget={byShares ? { budget, onChange: setBudget, message: budgetMessage } : undefined}
        cadence={{ cadence, onCadenceChange: setCadence, months, onMonthsChange: setMonths, message: cadenceMessage }}
        first={{
          value: first,
          picked: !!firstPick.date,
          min: period.start,
          max: end,
          onPick: (date) => setFirstPick({ date, start: period.start }),
          onFollow: () => setFirstPick(NO_PICK),
          message: firstMessage,
        }}
      />
    ),
    summary: {
      subject: symbol,
      how: dcaHow({
        unit: { byShares, amount: amountPerPurchase, shares: amountUnit.shares, perRound, defaultFx },
        cadenceLabel: cadenceText(cadence, months, first, monthDay),
        rounds,
        daily: cadence === 'DAILY',
        budget: byShares ? budget : '',
      }),
    },
    errorCount: countErrors([symbolMessage, periodMessage, amountMessage, budgetMessage, cadenceMessage, firstMessage]),
    harvest: true,
    saved: { amount: amountPerPurchase, unit: amountUnit.unit, shares: amountUnit.shares, budget, cadence, months, firstPick },
    load: (saved) => {
      const next = pickValues(DEFAULTS, saved);
      setAmountPerPurchase(next.amount);
      amountUnit.setUnit(oneOf(next.unit, AMOUNT_UNITS, 'AMOUNT'));
      amountUnit.setShares(next.shares);
      setBudget(next.budget);
      setCadence(oneOf(next.cadence, CADENCES, 'MONTHLY'));
      setMonths(next.months);
      setFirstPick(next.firstPick);
    },
    prepare: (ctx) => {
      const built = buildDcaRequest(
        {
          startDate: period.start,
          endDate: period.end,
          amountPerPurchase,
          unit: amountUnit.unit,
          shares: amountUnit.shares,
          cadence,
          months,
          firstPurchaseDate: firstPick.date,
          firstPickedStart: firstPick.start,
          budget: byShares ? budget : '',
          ...options.values,
        },
        symbol,
        ctx,
      );
      if ('error' in built) return built;
      return strategyRun({
        request: built.request,
        call: backtestApi.runDcaStrategy,
        mode: 'dca',
        fxMode: options.values.fxMode,
        failureMessage: 'DCA 전략 실행에 실패했습니다.',
        budget: built.request.totalInvestmentLimit,
      });
    },
    renderResult: (result, inputs) =>
      result.mode === 'dca' ? (
        <DcaConditionalResult
          kind="dca"
          result={result}
          symbol={inputs.symbol}
          startDate={inputs.start}
          budget={result.budget}
        />
      ) : null,
  };
};
