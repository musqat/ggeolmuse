import React from 'react';
import type { PerformanceMetrics, PeriodReturn, RollingReturn } from '../../../services/api';
import { NO_VALUE, formatPercent } from '../../../utils/format';
import { percentOrDash, ratioOrDash } from './resultValues';
import { DetailRow, DetailSection } from './DetailSection';

interface RiskDetailProps {
  metrics?: PerformanceMetrics | null;
  other?: PerformanceMetrics | null;
  otherLabel: string;
  timeWeighted?: boolean;
}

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

// 상세 칸 "위험": 변동성 · 샤프 · 소르티노 · 칼마 · 낙폭 기간 · 가장 나빴던 달과 해, 쉬운 설명
export const RiskDetail: React.FC<RiskDetailProps> = ({ metrics, other, otherLabel, timeWeighted }) => (
  <DetailSection title="위험">
    <DetailRow label="변동성(연)" value={percentOrDash(metrics?.volatility)} />
    <p className="text-xs text-tx-2 pb-2">
      날마다 값이 출렁인 정도를 1년으로 늘린 값 · {otherLabel} 기준 {percentOrDash(other?.volatility)}
    </p>
    <DetailRow label="샤프 비율" value={ratioOrDash(metrics?.sharpe)} />
    <p className="text-xs text-tx-2 pb-2">
      출렁임 대비 수익, 1 넘으면 좋은 편(무위험 연 3%) · {otherLabel} 기준 {ratioOrDash(other?.sharpe)}
    </p>
    <DetailRow label="소르티노 비율" value={ratioOrDash(metrics?.sortino)} />
    <p className="text-xs text-tx-2 pb-2">내린 날의 출렁임만 대비한 수익 · {otherLabel} 기준 {ratioOrDash(other?.sortino)}</p>
    <DetailRow label="칼마 비율" value={ratioOrDash(metrics?.calmar)} />
    <p className="text-xs text-tx-2 pb-2">최대 낙폭 대비 연평균 수익 · {otherLabel} 기준 {ratioOrDash(other?.calmar)}</p>
    <DetailRow
      label="가장 긴 낙폭 기간"
      value={metrics?.longestDrawdownDays != null ? `${metrics.longestDrawdownDays}일` : NO_VALUE}
    />
    <DetailRow label="가장 나빴던 달" value={periodOrDash(metrics?.worstMonth)} />
    <DetailRow label="가장 나빴던 해" value={periodOrDash(metrics?.worstYear)} />
    {metrics?.rollingReturns?.map((rolling) => <RollingRow key={rolling.years} rolling={rolling} />)}
    {timeWeighted && <p className="text-xs text-tx-2">입금을 뺀 시간가중 수익률로 셈</p>}
  </DetailSection>
);
