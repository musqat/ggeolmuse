import React from 'react';
import { useQuery } from '@tanstack/react-query';
import { backtestApi, type MaCrossStrategyRequest, type MaSensitivityCell } from '../../../services/api';
import { formatPercent, formatSigned } from '../../../utils/format';
import { getApiErrorMessage } from '../../../utils/apiError';
import { heatClass, windowCandidates } from './sensitivityWindows';

// 칸 하나(수익률 · 낙폭 · 순위, 실행하지 않은 칸은 회색 빈 칸)
const GridCell: React.FC<{ cell: MaSensitivityCell; maxAbs: number }> = ({ cell, maxAbs }) => {
  if (!cell.available) return <td className="border border-line bg-hover/40 px-2 py-2" aria-label="실행하지 않음" />;
  return (
    <td
      className={`border px-2 py-2 text-center text-sm ${heatClass(cell.totalReturnPercent, maxAbs)} ${
        cell.selected ? 'border-2 border-brand font-semibold' : 'border-line'
      }`}
      aria-label={`${cell.shortWindow}일 · ${cell.longWindow}일`}
    >
      <span className="block text-tx-1">{formatSigned(cell.totalReturnPercent, formatPercent)}</span>
      <span className="block text-xs text-tx-2">
        {cell.mdd == null ? '-' : formatPercent(cell.mdd)} · {cell.rank}위
      </span>
    </td>
  );
};

// 이동평균 교차 결과의 기간 민감도 탭(고른 기간 주변 후보 격자를 한 번 실행해 수익률 히트맵)
export const SensitivityGrid: React.FC<{ request: MaCrossStrategyRequest }> = ({ request }) => {
  const shortWindows = windowCandidates(request.shortWindow ?? 20);
  const longWindows = windowCandidates(request.longWindow ?? 60);
  const grid = useQuery({
    queryKey: ['ma-sensitivity', request],
    queryFn: async () =>
      (await backtestApi.runMaCrossSensitivity({ strategy: request, shortWindows, longWindows })).data,
    staleTime: Infinity,
    retry: false,
  });

  if (grid.isPending) return <p className="py-8 text-center text-sm text-tx-2">주변 기간 격자를 계산하는 중...</p>;
  if (grid.isError) {
    return (
      <p role="alert" className="py-8 text-center text-sm text-loss">
        {getApiErrorMessage(grid.error, '기간 민감도를 계산하지 못했습니다.')}
      </p>
    );
  }
  const { cells, selectedRank } = grid.data;
  const ran = cells.filter((cell) => cell.available);
  const maxAbs = Math.max(0, ...ran.map((cell) => Math.abs(cell.totalReturnPercent ?? 0)));
  const at = (shortWindow: number, longWindow: number) =>
    cells.find((cell) => cell.shortWindow === shortWindow && cell.longWindow === longWindow);

  return (
    <div className="space-y-3">
      <p className="text-sm text-tx-2">
        고른 기간 {selectedRank == null ? '' : `${ran.length}칸 가운데 ${selectedRank}위 · `}주변 칸도 고르게 좋으면 우연이 아닐
        가능성이 큼
      </p>
      <div className="overflow-x-auto">
        <table className="border-collapse">
          <thead>
            <tr>
              <th className="px-2 py-1 text-xs font-medium text-tx-2">짧은 \ 긴</th>
              {grid.data.longWindows.map((longWindow) => (
                <th key={longWindow} scope="col" className="px-2 py-1 text-xs font-medium text-tx-2">
                  {longWindow}일
                </th>
              ))}
            </tr>
          </thead>
          <tbody>
            {grid.data.shortWindows.map((shortWindow) => (
              <tr key={shortWindow}>
                <th scope="row" className="px-2 py-1 text-xs font-medium text-tx-2">
                  {shortWindow}일
                </th>
                {grid.data.longWindows.map((longWindow) => {
                  const cell = at(shortWindow, longWindow);
                  return cell ? <GridCell key={longWindow} cell={cell} maxAbs={maxAbs} /> : <td key={longWindow} />;
                })}
              </tr>
            ))}
          </tbody>
        </table>
      </div>
      <p className="text-xs text-tx-2">칸: 수익률 · 최대 낙폭 · 순위(원화 기준, 세금 떼기 전), 굵은 테두리는 고른 기간</p>
    </div>
  );
};
