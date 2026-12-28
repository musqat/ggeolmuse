import React from 'react';
import type { BacktestHistoryDto } from '../../../services/api';
import { formatKrw, formatPercent, formatSigned } from '../../../utils/format';
import { formatSavedDate } from '../shared/backtestDisplay';
import { percentOrDash } from '../results/resultValues';
import { settingDiff } from './historyRows';

const krwOrDash = (value: number | null | undefined) => (value == null ? '-' : formatKrw(value));

// 고른 두 기록의 설정 차이와 결과 숫자를 나란히 보이는 칸
export const HistoryCompare: React.FC<{ left: BacktestHistoryDto; right: BacktestHistoryDto; onClose: () => void }> = ({
  left,
  right,
  onClose,
}) => {
  const diffs = settingDiff(left.requestParams, right.requestParams);
  const rows: [string, string, string][] = [
    ['수익률(세금 떼기 전)', formatSigned(left.totalReturnPercent, formatPercent), formatSigned(right.totalReturnPercent, formatPercent)],
    ['최종 자산(세금 떼기 전)', krwOrDash(left.finalAssetKrw), krwOrDash(right.finalAssetKrw)],
    ['연평균 수익률', percentOrDash(left.cagr), percentOrDash(right.cagr)],
    ['최대 낙폭', percentOrDash(left.mdd), percentOrDash(right.mdd)],
  ];

  return (
    <section aria-label="두 기록 비교" className="mb-4 rounded-xl border border-line/50 bg-surface p-4">
      <div className="mb-3 flex items-center justify-between">
        <h3 className="text-lg font-semibold text-tx-1">두 기록 비교</h3>
        <button type="button" onClick={onClose} className="rounded-btn px-2 py-1 text-sm text-tx-2 hover:bg-hover">
          닫기
        </button>
      </div>
      <table className="w-full text-sm">
        <thead>
          <tr className="text-left text-xs text-tx-2">
            <th className="py-1 pr-4 font-medium">
              <span className="sr-only">항목</span>
            </th>
            <th className="py-1 pr-4 font-medium">{formatSavedDate(left.createdAt)}</th>
            <th className="py-1 font-medium">{formatSavedDate(right.createdAt)}</th>
          </tr>
        </thead>
        <tbody className="divide-y divide-line">
          {rows.map(([label, a, b]) => (
            <tr key={label}>
              <th scope="row" className="py-1 pr-4 text-left font-normal text-tx-2">
                {label}
              </th>
              <td className="py-1 pr-4 text-tx-1">{a}</td>
              <td className="py-1 text-tx-1">{b}</td>
            </tr>
          ))}
          {diffs.map((diff) => (
            <tr key={diff.key}>
              <th scope="row" className="py-1 pr-4 text-left font-normal text-tx-2">
                {diff.label}
              </th>
              <td className="py-1 pr-4 break-all text-tx-1">{diff.left}</td>
              <td className="py-1 break-all text-tx-1">{diff.right}</td>
            </tr>
          ))}
        </tbody>
      </table>
      {diffs.length === 0 && <p className="mt-2 text-xs text-tx-2">설정이 같음</p>}
    </section>
  );
};
