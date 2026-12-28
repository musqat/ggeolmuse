import React from 'react';
import type { SellToday, YearEndOutcome } from '../../../services/api';
import { gainLossClass } from '../../../utils/gainLoss';
import { formatKrw, formatReadableWon } from '../../../utils/format';

const HEAD = 'py-1.5 pl-3 text-right font-normal';
const CELL = 'py-2 pl-3 text-right tabular-nums whitespace-nowrap';

const gainText = (gainKrw: number) => {
  const gain = Math.round(gainKrw);
  if (gain === 0) return '차이 없음';
  return `${formatReadableWon(Math.abs(gain))} ${gain > 0 ? '더' : '덜'} 남음`;
};

const Row: React.FC<{ label: string; outcome: YearEndOutcome; applied: boolean }> = ({ label, outcome, applied }) => (
  <tr className={`border-b border-line/50 last:border-0 ${applied ? 'font-semibold text-tx-1' : 'text-tx-2'}`}>
    <th scope="row" className="py-2 text-left font-[inherit]">
      {label}
      {applied && <span className="ml-1.5 whitespace-nowrap rounded-full bg-elevated px-2 py-px text-xs font-normal text-tx-1">지금 결과</span>}
    </th>
    <td className={CELL}>{formatKrw(outcome.taxKrw + outcome.costKrw)}</td>
    <td className={CELL}>{formatKrw(outcome.amountKrw)}</td>
  </tr>
);

// 연말마다 250만원 공제를 채울 때와 아닐 때 두 줄 비교(기간이 2년이 안 되면 안내 한 줄, 양도세를 끄면 없음)
export const YearEndComparisonCard: React.FC<{ sellToday?: SellToday | null }> = ({ sellToday }) => {
  if (!sellToday?.capitalGainsTax) return null;
  const { yearEnd, amountKrw } = sellToday;
  if (!yearEnd) {
    return <p className="px-1 text-sm text-tx-2">연말마다 250만원 공제 채우기: 2년 이상이면 비교할 수 있음</p>;
  }
  const filled = yearEnd.with.amountKrw === amountKrw && yearEnd.without.amountKrw !== amountKrw;
  const plain = yearEnd.without.amountKrw === amountKrw && yearEnd.with.amountKrw !== amountKrw;
  return (
    <section className="rounded-xl border border-line/50 bg-surface p-5 shadow-sm sm:p-6">
      <div className="mb-2 flex flex-wrap items-baseline justify-between gap-x-3 gap-y-1">
        <h3 className="text-base font-semibold text-tx-1">연말마다 250만원 공제 채우기</h3>
        <span className={`text-sm font-semibold ${gainLossClass(yearEnd.gainKrw) || 'text-tx-2'}`}>{gainText(yearEnd.gainKrw)}</span>
      </div>
      <table className="w-full text-sm">
        <thead className="text-xs text-tx-2">
          <tr className="border-b border-line/50">
            <th scope="col" className="py-1.5 text-left font-normal">방법</th>
            <th scope="col" className={HEAD}>세금 + 비용</th>
            <th scope="col" className={HEAD}>손에 쥐는 돈</th>
          </tr>
        </thead>
        <tbody>
          <Row label="안 채움" outcome={yearEnd.without} applied={plain} />
          <Row label="채움" outcome={yearEnd.with} applied={filled} />
        </tbody>
      </table>
    </section>
  );
};
