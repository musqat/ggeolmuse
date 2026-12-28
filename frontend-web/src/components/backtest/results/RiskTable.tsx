import React from 'react';
import type { PerformanceMetrics, RelativeMetrics } from '../../../services/api';
import { InfoTip } from '../../common/InfoTip';
import { INDEX_NAME } from './sellToday';
import { metricLines, metricText, RELATIVE, RETURN_AND_RISK, RETURN_FOR_RISK, type MetricInfo } from './metricInfo';

const NUMBER = 'py-2 pl-3 text-right tabular-nums whitespace-nowrap';
const GROUP = 'pb-1 pt-4 text-left text-xs font-medium text-tx-2';

interface RiskTableProps {
  mine?: PerformanceMetrics | null;
  // 없으면 지수 열 없음
  index?: PerformanceMetrics | null;
}

// 자세히 "위험": 수익과 위험 · 위험 대비 수익 두 묶음, 내 결과는 진하게 · 지수는 흐리게
export const RiskTable: React.FC<RiskTableProps> = ({ mine, index }) => {
  const rows = (infos: MetricInfo<PerformanceMetrics>[]) =>
    infos.map((info) => (
      <tr key={info.label} className="border-b border-line/50">
        <th scope="row" className="py-2 text-left font-normal text-tx-2">
          {info.label}
          <InfoTip name={info.label} lines={metricLines(info, mine)} />
        </th>
        <td className={`${NUMBER} font-semibold text-tx-1`}>{metricText(info, mine)}</td>
        {index && <td className={`${NUMBER} text-tx-2`}>{metricText(info, index)}</td>}
      </tr>
    ));
  const columns = index ? 3 : 2;
  return (
    <table className="w-full text-sm">
      <thead className="text-xs">
        <tr className="border-b border-line">
          <th scope="col" className="py-1.5 text-left font-normal text-tx-2">지표</th>
          <th scope="col" className="py-1.5 pl-3 text-right font-semibold text-tx-1">내 결과</th>
          {index && <th scope="col" className="py-1.5 pl-3 text-right font-normal text-tx-2">{INDEX_NAME}</th>}
        </tr>
      </thead>
      <tbody>
        <tr>
          <th scope="colgroup" colSpan={columns} className={GROUP}>수익과 위험</th>
        </tr>
        {rows(RETURN_AND_RISK)}
        <tr>
          <th scope="colgroup" colSpan={columns} className={GROUP}>위험 대비 수익</th>
        </tr>
        {rows(RETURN_FOR_RISK)}
      </tbody>
    </table>
  );
};

// 자세히 "지수와의 관계": 베타 · 알파 · 상관계수 · 추적 오차 · 정보 비율
export const RelativeTable: React.FC<{ relative: RelativeMetrics }> = ({ relative }) => (
  <table className="w-full text-sm">
    <tbody>
      {RELATIVE.map((info) => (
        <tr key={info.label} className="border-b border-line/50 last:border-0">
          <th scope="row" className="py-2 text-left font-normal text-tx-2">
            {info.label}
            <InfoTip name={info.label} lines={metricLines(info, relative)} />
          </th>
          <td className={`${NUMBER} font-semibold text-tx-1`}>{metricText(info, relative)}</td>
        </tr>
      ))}
    </tbody>
  </table>
);
