import React from 'react';
import type { PerformanceMetrics } from '../../../services/api';
import { InfoTip } from '../../common/InfoTip';
import { metricLines, metricText, RISK_ONLY } from './metricInfo';
import { DetailRow, DetailSection } from './DetailSection';
import { PeriodReturns } from './PeriodReturns';

interface RiskDetailProps {
  metrics?: PerformanceMetrics | null;
  other?: PerformanceMetrics | null;
  otherLabel: string;
  timeWeighted?: boolean;
}

// 비교 결과 상세의 "위험": 변동성 · 샤프 · 소르티노 · 칼마 · 낙폭 기간(다른 통화 값은 작게) · 가장 나빴던 달과 해
export const RiskDetail: React.FC<RiskDetailProps> = ({ metrics, other, otherLabel, timeWeighted }) => (
  <DetailSection title="위험">
    {RISK_ONLY.map((info) => (
      <DetailRow
        key={info.label}
        label={info.label}
        tip={<InfoTip name={info.label} lines={metricLines(info, metrics)} />}
        value={
          <>
            {metricText(info, metrics)}
            {other && <span className="block text-xs font-normal text-tx-2">{otherLabel} 기준 {metricText(info, other)}</span>}
          </>
        }
      />
    ))}
    <PeriodReturns metrics={metrics} />
    {timeWeighted && <p className="text-xs text-tx-2">입금을 뺀 시간가중 수익률로 셈</p>}
  </DetailSection>
);
