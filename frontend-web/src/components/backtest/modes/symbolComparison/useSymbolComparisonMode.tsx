import { backtestApi } from '@services/api';
import { SymbolComparisonForm } from '../../forms/SymbolComparisonForm';
import { SymbolComparisonResult } from '../../results/SymbolComparisonResult';
import { type ModeController, type SharedModeProps, withSource } from '../types';
import { commonFields } from '../commonFields';
import { buildSymbolComparisonRequest } from './request';
import { DEFAULTS, MAX_SYMBOLS, readSaved } from './values';
import { useModeValues } from '../useModeValues';
import { amountIssue, countErrors, symbolIssue, symbolsIssue } from '../../settings/checks';
import { formatReadableWon } from '../../../../utils/format';

const LABEL = '종목마다 금액';

// 요약 첫 줄의 종목(셋까지, 나머지는 외 N)
const subjectOf = (symbols: string[]) =>
  `${symbols.slice(0, 3).join(', ')}${symbols.length > 3 ? ` 외 ${symbols.length - 3}` : ''}` || '종목';

export const useSymbolComparisonMode = (shared: SharedModeProps): ModeController => {
  const { symbol, supportedSymbols, period, options } = shared;
  const mode = useModeValues(DEFAULTS, readSaved);
  const { values, on } = mode;
  const { symbols, investment } = values;
  const { periodField, periodMessage } = commonFields(shared);

  const symbolsMessage = symbolsIssue(symbols);
  const amountMessage = amountIssue({ byShares: false, amount: investment, shares: '', label: LABEL });

  const addSymbol = (next: string) => {
    if (symbols.length < MAX_SYMBOLS && !symbols.includes(next)) on('symbols')([...symbols, next]);
  };

  return {
    id: 'compare-symbols',
    description: '같은 방식으로 여러 종목의 결과 비교',
    showsChartLink: false,
    form: (
      <SymbolComparisonForm
        symbols={{
          symbols,
          onAdd: addSymbol,
          onRemove: (removed) => on('symbols')(symbols.filter((s) => s !== removed)),
          supportedSymbols,
          message: symbolsMessage,
        }}
        period={periodField}
        amount={{ label: LABEL, amount: investment, onAmountChange: on('investment'), message: amountMessage }}
      />
    ),
    summary: {
      subject: subjectOf(symbols),
      how: `종목마다 ${formatReadableWon(parseFloat(investment))}`,
    },
    errorCount: countErrors([symbolsMessage, periodMessage, amountMessage]),
    saved: values,
    load: mode.load,
    // 보던 종목을 맨 앞에(목록에 있는 종목만, 10개까지)
    onEnter: () => {
      if (symbolIssue(symbol, supportedSymbols) || symbols.includes(symbol)) return;
      on('symbols')([symbol, ...symbols].slice(0, MAX_SYMBOLS));
    },
    prepare: (ctx) => {
      const built = buildSymbolComparisonRequest(
        {
          symbols,
          purchaseDate: period.start,
          saleDate: period.end,
          investment,
          ...options.values,
        },
        ctx,
      );
      if ('error' in built) return built;
      const { request } = built;
      return {
        execute: async (source) => ({
          ...(await backtestApi.compareSymbols(withSource(request, source))).data,
          mode: 'compare-symbols' as const,
        }),
        mode: 'compare-symbols',
        historyType: 'COMPARISON',
        params: request,
        fxMode: options.values.fxMode,
        failureMessage: '종목 비교 실행에 실패했습니다.',
      };
    },
    renderResult: (result, inputs) =>
      result.mode === 'compare-symbols' ? (
        <SymbolComparisonResult result={result} comparePurchaseDate={inputs.start} compareSaleDate={inputs.end} />
      ) : null,
  };
};
