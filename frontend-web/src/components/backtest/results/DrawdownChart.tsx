import React, { useMemo } from 'react';
import { Area, AreaChart, CartesianGrid, ReferenceArea, ResponsiveContainer, Tooltip, XAxis, YAxis } from 'recharts';
import type { DailyValue, PerformanceMetrics } from '../../../services/api';
import { formatPercent, formatSigned } from '../../../utils/format';
import { AXIS_PROPS, CHART_MARGIN, GRID_PROPS, TOOLTIP_PROPS, dateAxis } from '@components/charts/backtest/shared/chartStyle';
import type { MetricCurrency } from './CurrencyToggle';
import { drawdownSeries } from './assetSeries';

const FALL_COLOR = 'rgb(var(--loss))';
const NAME = '고점 대비 낙폭';

interface DrawdownChartProps {
  dailyValues?: DailyValue[];
  currency: MetricCurrency;
  metrics?: PerformanceMetrics | null;
}

// 날마다 그날까지 고점 대비 낙폭(0 아래 영역)과 최대 낙폭 구간
export const DrawdownChart: React.FC<DrawdownChartProps> = ({ dailyValues, currency, metrics }) => {
  const points = useMemo(() => drawdownSeries(dailyValues ?? [], currency), [dailyValues, currency]);

  if (points.length < 2) {
    return <p className="text-sm text-tx-2 py-8 text-center">이 결과에는 일별 낙폭이 없습니다</p>;
  }

  const peak = metrics?.mddPeakDate;
  const trough = metrics?.mddTroughDate;

  return (
    <div className="space-y-2">
      {metrics?.mdd != null && peak && trough && (
        <p className="text-sm text-tx-2">
          최대 낙폭 {formatPercent(metrics.mdd)} · {peak} 고점 → {trough} 저점 ·{' '}
          {metrics.mddRecoveryDate ? `${metrics.mddRecoveryDate} 회복` : '아직 회복 전'}
        </p>
      )}
      <ResponsiveContainer width="100%" height={260}>
        <AreaChart data={points} margin={CHART_MARGIN}>
          <CartesianGrid {...GRID_PROPS} />
          <XAxis dataKey="date" {...AXIS_PROPS} {...dateAxis(points.map((p) => p.date))} />
          <YAxis {...AXIS_PROPS} tickFormatter={(value: number) => `${Math.round(value)}%`} domain={['auto', 0]} />
          <Tooltip {...TOOLTIP_PROPS} formatter={(value: number) => [formatSigned(value, formatPercent), NAME]} />
          {peak && trough && <ReferenceArea x1={peak} x2={trough} fill={FALL_COLOR} fillOpacity={0.08} />}
          <Area
            type="monotone"
            dataKey="drawdown"
            name={NAME}
            stroke={FALL_COLOR}
            fill={FALL_COLOR}
            fillOpacity={0.2}
            baseValue={0}
            isAnimationActive={false}
          />
        </AreaChart>
      </ResponsiveContainer>
    </div>
  );
};
