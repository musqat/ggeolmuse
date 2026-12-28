import React from 'react';
import type { PerformanceMetrics, PeriodReturn, RollingReturn } from '../../../services/api';
import { NO_VALUE, formatPercent } from '../../../utils/format';
import { DetailRow } from './DetailSection';

const periodOrDash = (value: PeriodReturn | null | undefined) =>
  value ? `${value.period} ${formatPercent(value.returnPercent)}` : NO_VALUE;

// 롤링 창 한 줄(최저 · 가운데 · 최고)과 아래 창 수 · 수익 난 비율
const RollingRow: React.FC<{ rolling: RollingReturn }> = ({ rolling }) => (
  <>
    <DetailRow
      label={`${rolling.years}년 롤링(연)`}
      value={`${formatPercent(rolling.worst)} · ${formatPercent(rolling.median)} · ${formatPercent(rolling.best)}`}
    />
    <p className="text-xs text-tx-2 pb-2">
      최저 · 가운데 · 최고, 창 {rolling.windows}개 가운데 {formatPercent(rolling.positivePercent)} 수익
    </p>
  </>
);

// 가장 나빴던 달 · 해와 롤링 수익률 줄
export const PeriodReturns: React.FC<{ metrics?: PerformanceMetrics | null }> = ({ metrics }) => (
  <>
    <DetailRow label="가장 나빴던 달" value={periodOrDash(metrics?.worstMonth)} />
    <DetailRow label="가장 나빴던 해" value={periodOrDash(metrics?.worstYear)} />
    {metrics?.rollingReturns?.map((rolling) => <RollingRow key={rolling.years} rolling={rolling} />)}
  </>
);
