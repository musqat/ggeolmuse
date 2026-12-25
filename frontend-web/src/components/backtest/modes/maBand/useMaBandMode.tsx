import { backtestApi } from '@services/api';
import { MaBandStrategyForm } from '../../forms/MaBandStrategyForm';
import { DcaConditionalResult } from '../../results/DcaConditionalResult';
import type { ModeController, SharedModeProps } from '../types';
import { commonFields } from '../commonFields';
import { sellRulesOf, strategyRun } from '../strategyRun';
import { buildMaBandRequest } from './request';
import { DEFAULTS, readSaved } from './values';
import { useModeValues } from '../useModeValues';
import { sellRulesFieldOf, signalRulesFieldOf } from '../ruleFields';
import { amountIssue, bandIssues, countErrors } from '../../settings/checks';
import { maBandAbout, maBandHow } from '../../settings/summary';
import { singleTaxSale } from '../../shared/taxSale';

const LABEL = '원금';

export const useMaBandMode = (shared: SharedModeProps): ModeController => {
  const { symbol, supportedSymbols, period, options } = shared;
  const mode = useModeValues(DEFAULTS, readSaved);
  const { values, on } = mode;
  const { amount, window, upper, lower } = values;
  const { symbolField, periodField, symbolMessage, periodMessage } = commonFields(shared);
  const rules = signalRulesFieldOf(mode, symbol, supportedSymbols);
  const sellRules = sellRulesFieldOf(mode);

  const amountMessage = amountIssue({ byShares: false, amount, shares: '', label: LABEL });
  const bandMessages = bandIssues(window, upper, lower);

  return {
    id: 'ma-band',
    description: maBandAbout(window, upper, lower),
    showsChartLink: true,
    form: (
      <MaBandStrategyForm
        symbol={symbolField}
        period={periodField}
        amount={{ label: LABEL, amount, onAmountChange: on('amount'), message: amountMessage }}
        band={{
          window,
          onWindowChange: on('window'),
          upper,
          onUpperChange: on('upper'),
          lower,
          onLowerChange: on('lower'),
          messages: bandMessages,
        }}
        signal={rules.signal}
        execution={rules.execution}
        trailing={sellRules.trailing}
        partial={sellRules.partial}
      />
    ),
    summary: {
      subject: symbol,
      how: maBandHow({
        amount,
        window,
        upper,
        lower,
        signal: rules.signalSymbol,
        execution: rules.executionText,
        ...sellRules.texts,
      }),
    },
    errorCount: countErrors([
      symbolMessage,
      periodMessage,
      amountMessage,
      bandMessages.window,
      bandMessages.upper,
      bandMessages.lower,
      rules.message,
      ...sellRules.messages,
    ]),
    reinvestLocked: true,
    reinvestNote: '밴드는 배당을 현금으로',
    taxSale: singleTaxSale(options),
    harvest: true,
    saved: values,
    load: mode.load,
    prepare: (ctx) => {
      const built = buildMaBandRequest(
        {
          startDate: period.start,
          endDate: period.end,
          ...values,
          investment: amount,
          bandWindow: window,
          upperPercent: upper,
          lowerPercent: lower,
          signalSymbol: rules.signalSymbol,
          ...options.values,
        },
        symbol,
        ctx,
      );
      if ('error' in built) return built;
      return strategyRun({
        request: built.request,
        call: backtestApi.runMaBandStrategy,
        mode: 'ma-band',
        fxMode: options.values.fxMode,
        failureMessage: '이동평균 밴드 전략 실행에 실패했습니다.',
        band: { window: built.request.bandWindow, upperRate: built.request.upperRate, lowerRate: built.request.lowerRate },
        sellRules: sellRulesOf(built.request),
      });
    },
    renderResult: (result, inputs) =>
      result.mode === 'ma-band' ? (
        <DcaConditionalResult
          kind="ma-band"
          result={result}
          symbol={inputs.symbol}
          startDate={inputs.start}
          band={result.band}
          sellRules={result.sellRules}
        />
      ) : null,
  };
};
