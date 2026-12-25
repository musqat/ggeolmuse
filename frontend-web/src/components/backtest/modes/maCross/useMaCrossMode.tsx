import { backtestApi } from '@services/api';
import { MaCrossStrategyForm } from '../../forms/MaCrossStrategyForm';
import { DcaConditionalResult } from '../../results/DcaConditionalResult';
import type { ModeController, SharedModeProps } from '../types';
import { commonFields } from '../commonFields';
import { sellRulesOf, strategyRun } from '../strategyRun';
import { buildMaCrossRequest } from './request';
import { DEFAULTS, readSaved } from './values';
import { useModeValues } from '../useModeValues';
import { sellRulesFieldOf, signalRulesFieldOf } from '../ruleFields';
import { amountIssue, countErrors, windowIssues } from '../../settings/checks';
import { maCrossAbout, maCrossHow } from '../../settings/summary';
import { singleTaxSale } from '../../shared/taxSale';

const LABEL = '원금';

export const useMaCrossMode = (shared: SharedModeProps): ModeController => {
  const { symbol, supportedSymbols, period, options, isAuthenticated } = shared;
  const mode = useModeValues(DEFAULTS, readSaved);
  const { values, on } = mode;
  const { amount, short, long } = values;
  const { symbolField, periodField, symbolMessage, periodMessage } = commonFields(shared);
  const rules = signalRulesFieldOf(mode, symbol, supportedSymbols);
  const sellRules = sellRulesFieldOf(mode);

  const amountMessage = amountIssue({ byShares: false, amount, shares: '', label: LABEL });
  const windowMessages = windowIssues(short, long);

  return {
    id: 'ma-cross',
    description: maCrossAbout(short, long),
    showsChartLink: true,
    form: (
      <MaCrossStrategyForm
        symbol={symbolField}
        period={periodField}
        amount={{ label: LABEL, amount, onAmountChange: on('amount'), message: amountMessage }}
        windows={{
          short,
          onShortChange: on('short'),
          long,
          onLongChange: on('long'),
          messages: windowMessages,
        }}
        signal={rules.signal}
        execution={rules.execution}
        trailing={sellRules.trailing}
        partial={sellRules.partial}
      />
    ),
    summary: {
      subject: symbol,
      how: maCrossHow({
        amount,
        short,
        long,
        signal: rules.signalSymbol,
        execution: rules.executionText,
        ...sellRules.texts,
      }),
    },
    errorCount: countErrors([
      symbolMessage,
      periodMessage,
      amountMessage,
      windowMessages.short,
      windowMessages.long,
      rules.message,
      ...sellRules.messages,
    ]),
    reinvestLocked: true,
    reinvestNote: '이동평균 교차는 배당을 현금으로',
    taxSale: singleTaxSale(options),
    harvest: true,
    saved: values,
    load: mode.load,
    prepare: (ctx) => {
      const built = buildMaCrossRequest(
        {
          startDate: period.start,
          endDate: period.end,
          ...values,
          investment: amount,
          shortWindow: short,
          longWindow: long,
          signalSymbol: rules.signalSymbol,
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
