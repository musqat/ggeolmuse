import { useState } from 'react';
import { backtestApi } from '@services/api';
import { MaCrossStrategyForm } from '../../forms/MaCrossStrategyForm';
import { DcaConditionalResult } from '../../results/DcaConditionalResult';
import type { ModeController, SharedModeProps } from '../types';
import { commonFields } from '../commonFields';
import { sellRulesOf, strategyRun } from '../strategyRun';
import { buildMaCrossRequest } from './request';
import { MA_WINDOWS } from '../../shared/maWindows';
import { amountIssue, countErrors, windowIssues } from '../../settings/checks';
import { maCrossAbout, maCrossHow } from '../../settings/summary';
import { pickValues } from '../../settings/snapshot';
import { singleTaxSale } from '../../shared/taxSale';
import { useSignalSymbol } from '../useSignalSymbol';
import { useTrailingStop } from '../useTrailingStop';
import { usePartialTakeProfit } from '../usePartialTakeProfit';
import { useExecutionTiming } from '../useExecutionTiming';

const LABEL = '원금';
export const DEFAULTS = { amount: '1000000', short: MA_WINDOWS.short, long: MA_WINDOWS.long };

export const useMaCrossMode = (shared: SharedModeProps): ModeController => {
  const { symbol, supportedSymbols, period, options, isAuthenticated } = shared;
  const [investment, setInvestment] = useState(DEFAULTS.amount);
  const [shortWindow, setShortWindow] = useState(DEFAULTS.short);
  const [longWindow, setLongWindow] = useState(DEFAULTS.long);
  const { symbolField, periodField, symbolMessage, periodMessage } = commonFields(shared);
  const signal = useSignalSymbol(symbol, supportedSymbols);
  const trailing = useTrailingStop();
  const partial = usePartialTakeProfit();
  const execution = useExecutionTiming();

  const amountMessage = amountIssue({ byShares: false, amount: investment, shares: '', label: LABEL });
  const windowMessages = windowIssues(shortWindow, longWindow);

  return {
    id: 'ma-cross',
    label: '이동평균 교차',
    description: maCrossAbout(shortWindow, longWindow),
    showsChartLink: true,
    form: (
      <MaCrossStrategyForm
        symbol={symbolField}
        period={periodField}
        amount={{ label: LABEL, amount: investment, onAmountChange: setInvestment, message: amountMessage }}
        windows={{
          short: shortWindow,
          onShortChange: setShortWindow,
          long: longWindow,
          onLongChange: setLongWindow,
          messages: windowMessages,
        }}
        signal={signal.field}
        execution={execution.field}
        trailing={trailing.field}
        partial={partial.field}
      />
    ),
    summary: {
      subject: symbol,
      how: maCrossHow({
        amount: investment,
        short: shortWindow,
        long: longWindow,
        signal: signal.signalSymbol,
        execution: execution.text,
        trailing: trailing.text,
        partial: partial.text,
      }),
    },
    errorCount: countErrors([
      symbolMessage,
      periodMessage,
      amountMessage,
      windowMessages.short,
      windowMessages.long,
      signal.message,
      ...trailing.messages,
      ...partial.messages,
    ]),
    reinvestLocked: true,
    reinvestNote: '이동평균 교차는 배당을 현금으로',
    taxSale: singleTaxSale(options),
    harvest: true,
    saved: {
      amount: investment,
      short: shortWindow,
      long: longWindow,
      ...signal.saved,
      ...execution.saved,
      ...trailing.saved,
      ...partial.saved,
    },
    load: (saved) => {
      const next = pickValues(DEFAULTS, saved);
      setInvestment(next.amount);
      setShortWindow(next.short);
      setLongWindow(next.long);
      signal.load(saved);
      execution.load(saved);
      trailing.load(saved);
      partial.load(saved);
    },
    prepare: (ctx) => {
      const built = buildMaCrossRequest(
        {
          startDate: period.start,
          endDate: period.end,
          investment,
          shortWindow,
          longWindow,
          signalSymbol: signal.signalSymbol,
          executionTiming: execution.timing,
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
        call: backtestApi.runMaCrossStrategy,
        mode: 'ma-cross',
        fxMode: options.values.fxMode,
        failureMessage: '이동평균 교차 전략 실행에 실패했습니다.',
        windows: { short: built.request.shortWindow, long: built.request.longWindow },
        maCrossRequest: built.request,
        sellRules: sellRulesOf(built.request),
      });
    },
    renderResult: (result, inputs) =>
      result.mode === 'ma-cross' ? (
        <DcaConditionalResult
          kind="ma-cross"
          result={result}
          symbol={inputs.symbol}
          startDate={inputs.start}
          windows={result.windows}
          maCrossRequest={isAuthenticated ? result.maCrossRequest : undefined}
          sellRules={result.sellRules}
        />
      ) : null,
  };
};
