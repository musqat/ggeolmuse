import { useState } from 'react';
import { backtestApi, type PriceDirection } from '@services/api';
import { ConditionalStrategyForm } from '../../forms/ConditionalStrategyForm';
import { DcaConditionalResult } from '../../results/DcaConditionalResult';
import type { ModeController, SharedModeProps } from '../types';
import { commonFields } from '../commonFields';
import { sellRulesOf, strategyRun } from '../strategyRun';
import { buildConditionalRequest } from './request';
import { AMOUNT_UNITS, useAmountUnit, useRoundCost } from '../../shared/amountUnit';
import { hasSellRates } from '../../shared/sellRates';
import { useTrailingStop } from '../useTrailingStop';
import { usePartialTakeProfit } from '../usePartialTakeProfit';
import { DIRECTION_ORDER } from '../../shared/priceDirection';
import { countRounds } from '../../shared/dcaSchedule';
import { amountIssue, budgetIssue, countErrors, maxIssue, percentIssue, roundsIssue, sellIssue } from '../../settings/checks';
import { conditionalRoundIssue } from '../../shared/roundLimit';
import { conditionalHow } from '../../settings/summary';
import { oneOf, pickValues } from '../../settings/snapshot';
import { singleTaxSale } from '../../shared/taxSale';

const LABEL = '회당 금액';
export const DEFAULTS = {
  amount: '100000',
  unit: 'AMOUNT',
  shares: '1',
  budget: '1000000',
  maxPurchases: '',
  direction: 'DROP',
  percent: '5',
  takeProfit: '',
  stopLoss: '',
};

export const useConditionalMode = (shared: SharedModeProps): ModeController => {
  const { symbol, period, options } = shared;
  const [amountPerPurchase, setAmountPerPurchase] = useState(DEFAULTS.amount);
  const amountUnit = useAmountUnit();
  // 예산 · 최대 횟수는 비우면 제한 없음
  const [totalInvestment, setTotalInvestment] = useState(DEFAULTS.budget);
  const [maxPurchases, setMaxPurchases] = useState(DEFAULTS.maxPurchases);
  const [direction, setDirection] = useState<PriceDirection>('DROP');
  const [dropPercentage, setDropPercentage] = useState(DEFAULTS.percent);
  const [takeProfit, setTakeProfit] = useState(DEFAULTS.takeProfit); // 비우면 익절 안 함
  const [stopLoss, setStopLoss] = useState(DEFAULTS.stopLoss); // 비우면 손절 안 함
  const { end, symbolField, periodField, symbolMessage, periodMessage } = commonFields(shared);
  const trailing = useTrailingStop();
  const partial = usePartialTakeProfit();

  const byShares = amountUnit.unit === 'SHARES';
  const { perRound, defaultFx } = useRoundCost({
    symbol,
    startDate: period.start,
    unit: amountUnit.unit,
    shares: amountUnit.shares,
    amount: amountPerPurchase,
    options: options.values,
  });
  const sells = hasSellRates(takeProfit, stopLoss) || trailing.on || partial.on;

  const amountMessage = amountIssue({ byShares, amount: amountPerPurchase, shares: amountUnit.shares, label: LABEL });
  const budgetMessage = budgetIssue({ budget: totalInvestment, perRound, byShares });
  const percentMessage = percentIssue(dropPercentage);
  const sellMessage = sellIssue(takeProfit, stopLoss);
  const budgetValue = parseFloat(totalInvestment);
  const amountValue = parseFloat(amountPerPurchase);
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
    label: '조건부',
    description: '전날보다 정한 % 내리거나 오른 날 매수',
    showsChartLink: true,
    form: (
      <ConditionalStrategyForm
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
        budget={{ budget: totalInvestment, onChange: setTotalInvestment, message: budgetMessage }}
        condition={{
          direction,
          onDirectionChange: setDirection,
          percent: dropPercentage,
          onPercentChange: setDropPercentage,
          message: percentMessage,
        }}
        sell={{
          takeProfit,
          onTakeProfitChange: setTakeProfit,
          stopLoss,
          onStopLossChange: setStopLoss,
          message: sellMessage,
        }}
        trailing={trailing.field}
        max={{
          value: maxPurchases,
          onChange: setMaxPurchases,
          placeholder: totalInvestment.trim() ? '예산 한도까지' : '제한 없음',
          message: maxMessage,
        }}
        partial={partial.field}
      />
    ),
    summary: {
      subject: symbol,
      how: conditionalHow({
        percent: dropPercentage,
        direction,
        unit: { byShares, amount: amountPerPurchase, shares: amountUnit.shares, perRound, defaultFx },
        budget: totalInvestment,
        maxPurchases,
        weekdays: countRounds('DAILY', 1, period.start, end),
        takeProfit,
        stopLoss,
        trailing: trailing.text,
        partial: partial.text,
      }),
    },
    errorCount: countErrors([
      symbolMessage,
      periodMessage,
      amountMessage,
      budgetMessage,
      percentMessage,
      sellMessage,
      ...trailing.messages,
      maxMessage,
      ...partial.messages,
    ]),
    reinvestLocked: sells,
    taxSale: singleTaxSale(options),
    harvest: true,
    saved: {
      amount: amountPerPurchase,
      unit: amountUnit.unit,
      shares: amountUnit.shares,
      budget: totalInvestment,
      maxPurchases,
      direction,
      percent: dropPercentage,
      takeProfit,
      stopLoss,
      ...trailing.saved,
      ...partial.saved,
    },
    load: (saved) => {
      const next = pickValues(DEFAULTS, saved);
      setAmountPerPurchase(next.amount);
      amountUnit.setUnit(oneOf(next.unit, AMOUNT_UNITS, 'AMOUNT'));
      amountUnit.setShares(next.shares);
      setTotalInvestment(next.budget);
      setMaxPurchases(next.maxPurchases);
      setDirection(oneOf(next.direction, DIRECTION_ORDER, 'DROP'));
      setDropPercentage(next.percent);
      setTakeProfit(next.takeProfit);
      setStopLoss(next.stopLoss);
      trailing.load(saved);
      partial.load(saved);
    },
    prepare: (ctx) => {
      const built = buildConditionalRequest(
        {
          startDate: period.start,
          endDate: period.end,
          amountPerPurchase,
          unit: amountUnit.unit,
          shares: amountUnit.shares,
          totalInvestment,
          maxPurchases,
          direction,
          dropPercentage,
          takeProfit,
          stopLoss,
          trailingStop: trailing.stop,
          trailingSell: trailing.sell,
          partialTakeProfits: partial.steps,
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
