import { backtestApi } from '@services/api';
import { SimpleStrategyForm } from '../../forms/SimpleStrategyForm';
import { SimpleResult } from '../../results/SimpleResult';
import { type ModeController, type SharedModeProps, withSource } from '../types';
import { commonFields } from '../commonFields';
import { buildSimpleRequest } from './request';
import { DEFAULTS, readSaved } from './values';
import { useModeValues } from '../useModeValues';
import { amountUnitOf } from '../ruleFields';
import { useRoundCost } from '../../shared/amountUnit';
import { amountIssue, countErrors } from '../../settings/checks';
import { simpleHow } from '../../settings/summary';

const LABEL = '금액';

export const useSimpleMode = (shared: SharedModeProps): ModeController => {
  const { symbol, period, options } = shared;
  const mode = useModeValues(DEFAULTS, readSaved);
  const { values, on } = mode;
  const { amount, unit, shares } = values;
  const { symbolField, periodField, symbolMessage, periodMessage } = commonFields(shared, { manualAction: true });
  const byShares = unit === 'SHARES';
  const { perRound, defaultFx } = useRoundCost({
    symbol,
    startDate: period.start,
    unit,
    shares,
    amount,
    options: options.values,
  });
  const amountMessage = amountIssue({ byShares, amount, shares, label: LABEL });

  return {
    id: 'simple',
    description: '시작일에 한 번에 사서 끝까지 보유',
    showsChartLink: true,
    form: (
      <SimpleStrategyForm
        symbol={symbolField}
        period={periodField}
        amount={{
          label: LABEL,
          sharesLabel: '주식 수',
          amount,
          onAmountChange: on('amount'),
          amountUnit: amountUnitOf(mode),
          perRound: byShares ? perRound : undefined,
          defaultFx,
          message: amountMessage,
        }}
      />
    ),
    summary: {
      subject: symbol,
      how: simpleHow({ byShares, amount, shares, perRound, defaultFx }),
    },
    errorCount: countErrors([symbolMessage, periodMessage, amountMessage]),
    harvest: true,
    saved: values,
    load: mode.load,
    prepare: (ctx) => {
      const built = buildSimpleRequest(
        {
          purchaseDate: period.start,
          saleDate: period.end,
          initialInvestment: amount,
          unit,
          shares,
          ...options.values,
        },
        symbol,
        ctx,
      );
      if ('error' in built) return built;
      const { request } = built;
      return {
        execute: async (source) => ({
          ...(await backtestApi.runSimulation(withSource(request, source))).data,
          mode: 'simple' as const,
        }),
        mode: 'simple',
        historyType: 'STRATEGY_SIMULATION',
        params: request,
        fxMode: options.values.fxMode,
        failureMessage: '백테스트 실행에 실패했습니다.',
      };
    },
    renderResult: (result, inputs) =>
      result.mode === 'simple' ? (
        <SimpleResult result={result} symbol={inputs.symbol} purchaseDate={inputs.start} />
      ) : null,
  };
};
