import { backtestApi } from '@services/api';
import { DCAStrategyForm } from '../../forms/DCAStrategyForm';
import { DcaConditionalResult } from '../../results/DcaConditionalResult';
import type { ModeController, SharedModeProps } from '../types';
import { commonFields } from '../commonFields';
import { strategyRun } from '../strategyRun';
import { buildDcaRequest } from './request';
import { DEFAULTS, readSaved } from './values';
import { useModeValues } from '../useModeValues';
import { amountUnitOf } from '../ruleFields';
import {
  cadenceText,
  countRounds,
  dayOfMonth,
  parseMonths,
  resolveFirstPurchase,
  NO_PICK,
} from '../../shared/dcaSchedule';
import { useRoundCost } from '../../shared/amountUnit';
import { amountIssue, budgetIssue, countErrors, firstIssue, monthsIssue, roundsIssue } from '../../settings/checks';
import { dcaRoundIssue } from '../../shared/roundLimit';
import { dcaHow } from '../../settings/summary';

const LABEL = '회당 금액';

export const useDcaMode = (shared: SharedModeProps): ModeController => {
  const { symbol, period, options } = shared;
  const mode = useModeValues(DEFAULTS, readSaved);
  const { values, on } = mode;
  const { amount, unit, shares, budget, cadence, months, firstPick } = values;
  const first = resolveFirstPurchase(period.start, cadence, firstPick) || period.start;
  const { end, symbolField, periodField, symbolMessage, periodMessage } = commonFields(shared, { from: first });

  const byShares = unit === 'SHARES';
  const { perRound, defaultFx } = useRoundCost({
    symbol,
    startDate: period.start,
    unit,
    shares,
    amount,
    options: options.values,
  });
  // 고른 날의 며칠(그 달에 없어 말일로 옮겨도 그대로)
  const monthDay = firstPick.date ? dayOfMonth(firstPick.date) : undefined;
  const rounds = countRounds(cadence, parseMonths(months) ?? 1, first, end, monthDay);

  const amountMessage = amountIssue({ byShares, amount, shares, label: LABEL });
  const budgetMessage = byShares ? budgetIssue({ budget, perRound, byShares }) : null;
  // 개월 수가 맞으면 회차 상한
  const cadenceMessage =
    monthsIssue(cadence, months) ??
    roundsIssue(dcaRoundIssue({ cadence, months: parseMonths(months) ?? 1, first, end, monthDay }));
  const firstMessage = firstIssue({ first, end, cadence, monthDay: monthDay ?? dayOfMonth(first) });

  return {
    id: 'dca',
    description: '정한 주기마다 같은 금액으로 매수',
    showsChartLink: true,
    form: (
      <DCAStrategyForm
        symbol={symbolField}
        period={periodField}
        amount={{
          label: LABEL,
          sharesLabel: '회당 주식 수',
          amount,
          onAmountChange: on('amount'),
          amountUnit: amountUnitOf(mode),
          perRound: byShares ? perRound : undefined,
          defaultFx,
          message: amountMessage,
        }}
        budget={byShares ? { budget, onChange: on('budget'), message: budgetMessage } : undefined}
        cadence={{ cadence, onCadenceChange: on('cadence'), months, onMonthsChange: on('months'), message: cadenceMessage }}
        first={{
          value: first,
          picked: !!firstPick.date,
          min: period.start,
          max: end,
          onPick: (date) => on('firstPick')({ date, start: period.start }),
          onFollow: () => on('firstPick')(NO_PICK),
          message: firstMessage,
        }}
      />
    ),
    summary: {
      subject: symbol,
      how: dcaHow({
        unit: { byShares, amount, shares, perRound, defaultFx },
        cadenceLabel: cadenceText(cadence, months, first, monthDay),
        rounds,
        daily: cadence === 'DAILY',
        budget: byShares ? budget : '',
      }),
    },
    errorCount: countErrors([symbolMessage, periodMessage, amountMessage, budgetMessage, cadenceMessage, firstMessage]),
    harvest: true,
    saved: values,
    load: mode.load,
    prepare: (ctx) => {
      const request = buildDcaRequest(
        {
          startDate: period.start,
          endDate: period.end,
          amountPerPurchase: amount,
          unit,
          shares,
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
      if (!request) return null;
      return strategyRun({
        request,
        call: backtestApi.runDcaStrategy,
        mode: 'dca',
        fxMode: options.values.fxMode,
        failureMessage: 'DCA 전략 실행에 실패했습니다.',
        budget: request.totalInvestmentLimit,
      });
    },
    renderResult: (result, inputs) =>
      result.mode === 'dca' ? (
        <DcaConditionalResult
          kind="dca"
          result={result}
          symbol={inputs.symbol}
          startDate={inputs.start}
          endDate={inputs.end}
          budget={result.budget}
        />
      ) : null,
  };
};
