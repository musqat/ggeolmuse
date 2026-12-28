import type { BacktestHistoryDto, SimulationResponse, StrategyResponse } from '../../../services/api';
import type { BacktestResult } from '../shared/backtestDisplay';

// 기록에 남기는 결과 숫자(서버 기록과 같은 네 칸)
export type ResultSummary = Pick<BacktestHistoryDto, 'totalReturnPercent' | 'finalAssetKrw' | 'cagr' | 'mdd'>;

type Measured = Pick<StrategyResponse | SimulationResponse, 'totalReturnPercent' | 'totalAssetKrw' | 'metricsKrw'>;

const summaryOf = ({ totalReturnPercent, totalAssetKrw, metricsKrw }: Measured): ResultSummary => ({
  totalReturnPercent,
  finalAssetKrw: totalAssetKrw,
  cagr: metricsKrw?.cagr,
  mdd: metricsKrw?.mdd,
});

// 결과 하나의 기록 숫자(비교는 수익률이 가장 높은 항목)
export const resultSummary = (result: BacktestResult): ResultSummary => {
  if (result.mode !== 'compare-symbols' && result.mode !== 'compare-strategies') return summaryOf(result as Measured);
  const best = result.bestPerformer;
  if (!best) return {};
  return {
    totalReturnPercent: best.totalReturnPercent,
    finalAssetKrw: best.additionalData?.totalAssetKrw ?? best.currentValueKrw,
    cagr: best.additionalData?.metricsKrw?.cagr,
    mdd: best.additionalData?.metricsKrw?.mdd,
  };
};
