import { backtestApi } from '@services/api';
import { ConditionalStrategyForm } from '../../forms/ConditionalStrategyForm';
import { DcaConditionalResult } from '../../results/DcaConditionalResult';
import type { ModeController, SharedModeProps } from '../types';
import { commonFields } from '../commonFields';
import { sellRulesOf, strategyRun } from '../strategyRun';
import { buildConditionalRequest } from './request';
import { DEFAULTS, readSaved } from './values';
import { useModeValues } from '../useModeValues';
import { amountUnitOf, sellRulesFieldOf } from '../ruleFields';
import { useRoundCost } from '../../shared/amountUnit';
import { hasSellRates } from '../../shared/sellRates';
import { countRounds } from '../../shared/dcaSchedule';
import { amountIssue, budgetIssue, countErrors, maxIssue, percentIssue, roundsIssue, sellIssue } from '../../settings/checks';
import { conditionalRoundIssue } from '../../shared/roundLimit';
import { conditionalHow } from '../../settings/summary';
import { singleTaxSale } from '../../shared/taxSale';

const LABEL = '회당 금액';

export const useConditionalMode = (shared: SharedModeProps): ModeController => {
  const { symbol, period, options } = shared;
  const mode = useModeValues(DEFAULTS, readSaved);
  const { values, on } = mode;
  const { amount, unit, shares, budget, maxPurchases, direction, percent, takeProfit, stopLoss } = values;
  const { end, symbolField, periodField, symbolMessage, periodMessage } = commonFields(shared);
  const rules = sellRulesFieldOf(mode);

  const byShares = unit === 'SHARES';
  const { perRound, defaultFx } = useRoundCost({
    symbol,
    startDate: period.start,
    unit,
    shares,
    amount,
    options: options.values,
  });
  const sells = hasSellRates(takeProfit, stopLoss) || rules.active;

  const amountMessage = amountIssue({ byShares, amount, shares, label: LABEL });
  const budgetMessage = budgetIssue({ budget, perRound, byShares });
  const percentMessage = percentIssue(percent);
  const sellMessage = sellIssue(takeProfit, stopLoss);
  const budgetValue = parseFloat(budget);
  const amountValue = parseFloat(amount);
  // 최대 횟수 칸이 맞으면 매수 회차 상한(예산은 회당 금액일 때만 셈)
  const maxMessage =
    maxIssue(maxPurchases) ??
    roundsIssue(
      conditionalRoundIssue({
        start: period.start,
        end,
        max: maxPurchases.trim() ? Number(maxPurchases) : undefined,
        affordable: !byShares && budgetValue > 0 && amountValue > 0 ? Math.floor(budgetValue / amountValue) : undefined,
        sells,
      }),
    );

  return {
    id: 'conditional',
    description: '전날보다 정한 % 내리거나 오른 날 매수',
    showsChartLink: true,
    form: (
      <ConditionalStrategyForm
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
        budget={{ budget, onChange: on('budget'), message: budgetMessage }}
        condition={{
          direction,
          onDirectionChange: on('direction'),
          percent,
          onPercentChange: on('percent'),
          message: percentMessage,
        }}
        sell={{
          takeProfit,
          onTakeProfitChange: on('takeProfit'),
          stopLoss,
          onStopLossChange: on('stopLoss'),
          message: sellMessage,
        }}
        trailing={rules.trailing}
        max={{
          value: maxPurchases,
          onChange: on('maxPurchases'),
          placeholder: budget.trim() ? '예산 한도까지' : '제한 없음',
          message: maxMessage,
        }}
        partial={rules.partial}
      />
    ),
    summary: {
      subject: symbol,
      how: conditionalHow({
        percent,
        direction,
        unit: { byShares, amount, shares, perRound, defaultFx },
        budget,
        maxPurchases,
        weekdays: countRounds('DAILY', 1, period.start, end),
        takeProfit,
        stopLoss,
        ...rules.texts,
      }),
    },
    errorCount: countErrors([
      symbolMessage,
      periodMessage,
      amountMessage,
      budgetMessage,
      percentMessage,
      sellMessage,
      maxMessage,
      ...rules.messages,
    ]),
    reinvestLocked: sells,
    taxSale: singleTaxSale(options),
    harvest: true,
    saved: values,
    load: mode.load,
    prepare: (ctx) => {
      const built = buildConditionalRequest(
        {
          startDate: period.start,
          endDate: period.end,
          ...values,
          amountPerPurchase: amount,
          totalInvestment: budget,
          dropPercentage: percent,
          ...options.values,
        },
        symbol,
        ctx,
      );
      if ('error' in built) return built;
      return strategyRun({
        request: built.request,
        call: backtestApi.runConditionalStrategy,
        mode: 'conditional',
        fxMode: options.values.fxMode,
        failureMessage: '조건부 전략 실행에 실패했습니다.',
        budget: built.request.totalInvestment,
        sellRules: sellRulesOf(built.request),
      });
    },
    renderResult: (result, inputs) =>
      result.mode === 'conditional' ? (
        <DcaConditionalResult
          kind="conditional"
          result={result}
          symbol={inputs.symbol}
          startDate={inputs.start}
          budget={result.budget}
          sellRules={result.sellRules}
        />
      ) : null,
  };
};
