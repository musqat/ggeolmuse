import React, { useMemo } from 'react';
import type { PeriodReturn } from '../../../services/api';
import { formatPercent, formatSigned, NO_VALUE } from '../../../utils/format';
import { gainLossClass } from '../../../utils/gainLoss';

const MONTHS = Array.from({ length: 12 }, (_, i) => i + 1);

interface MonthlyReturnsTableProps {
  returns?: PeriodReturn[];
}

// 해마다 한 줄 · 달마다 한 칸 수익률 표, 끝 칸은 그 해 달 수익률을 곱한 값
export const MonthlyReturnsTable: React.FC<MonthlyReturnsTableProps> = ({ returns }) => {
  const years = useMemo(() => {
    const byYear = new Map<string, Map<number, number>>();
    for (const { period, returnPercent } of returns ?? []) {
      const [year, month] = period.split('-');
      if (!byYear.has(year)) byYear.set(year, new Map());
      byYear.get(year)?.set(Number(month), returnPercent);
    }
    return [...byYear.entries()].map(([year, months]) => ({
      year,
      months,
      total: ([...months.values()].reduce((acc, r) => acc * (1 + r / 100), 1) - 1) * 100,
    }));
  }, [returns]);

  if (years.length === 0) {
    return <p className="text-sm text-tx-2 py-8 text-center">달마다 수익률을 낼 날이 없습니다</p>;
  }

  const cell = (value: number | undefined) =>
    value == null ? NO_VALUE : <span className={gainLossClass(value)}>{formatSigned(value, formatPercent)}</span>;

  return (
    <div className="overflow-x-auto">
      <table className="w-full text-xs tabular-nums">
        <thead>
          <tr className="text-tx-2">
            <th className="py-1 pr-2 text-left font-medium">해</th>
            {MONTHS.map((m) => (
              <th key={m} className="py-1 px-1 text-right font-medium">
                {m}월
              </th>
            ))}
            <th className="py-1 pl-2 text-right font-medium">해</th>
          </tr>
        </thead>
        <tbody>
          {years.map(({ year, months, total }) => (
            <tr key={year} className="border-t border-line/50">
              <td className="py-1 pr-2 text-tx-1">{year}</td>
              {MONTHS.map((m) => (
                <td key={m} className="py-1 px-1 text-right">
                  {cell(months.get(m))}
                </td>
              ))}
              <td className="py-1 pl-2 text-right font-medium">{cell(total)}</td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
};
