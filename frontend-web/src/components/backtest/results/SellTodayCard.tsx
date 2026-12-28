import React from 'react';
import type { PerformanceMetrics, SellToday } from '../../../services/api';
import { gainLossClass, hasValue } from '../../../utils/gainLoss';
import { formatKrw, formatPercent, formatReadableWon, formatSigned, NO_VALUE } from '../../../utils/format';
import { getTodayString } from '../../../utils/dateUtils';
import { formatPoint, indexGap, spanText } from './sellToday';
import { emptyCagrReason, NO_DAILY_METRICS } from './resultValues';

interface SellTodayCardProps {
  sellToday?: SellToday | null;
  // 원화 기준 지표(최대 낙폭)
  metrics?: PerformanceMetrics | null;
  // 결과의 첫날 · 평가일
  start?: string | null;
  end?: string | null;
  // 실행할 때 고른 끝 날짜(비우면 오늘)
  chosenEnd?: string;
  // 나눠 사는 결과
  timeWeighted?: boolean;
}

const Cell: React.FC<{ label: string; valueClassName: string; value: React.ReactNode; note: React.ReactNode }> = ({
  label,
  valueClassName,
  value,
  note,
}) => (
  <div className="flex min-w-0 items-baseline justify-between gap-3 border-t border-line/50 py-3 sm:block sm:border-t-0 sm:py-0">
    <dt className="shrink-0 text-sm text-tx-2">{label}</dt>
    <dd className="min-w-0 text-right sm:mt-1 sm:text-left">
      <div className={`text-lg font-bold tabular-nums sm:text-2xl ${valueClassName}`}>{value}</div>
      <div className="mt-0.5 text-xs text-tx-2 [word-break:keep-all]">{note}</div>
    </dd>
  </div>
);

const signedClass = (value: number | null | undefined) => (hasValue(value) ? gainLossClass(value) || 'text-tx-1' : 'text-tx-3');

const drawdownNote = (metrics: PerformanceMetrics | null | undefined) => {
  if (!hasValue(metrics?.mdd)) return NO_DAILY_METRICS;
  if (!metrics.mddPeakDate || !metrics.mddTroughDate) return '기간 중 하락 없음';
  return metrics.mddRecoveryDate ? `${metrics.mddRecoveryDate} 회복` : '아직 회복 전';
};

// 결과 맨 위 카드: 다 팔면 손에 쥐는 돈(세후) 하나를 크게, 그 아래 연평균 · 최대 낙폭 · 지수 대비
export const SellTodayCard: React.FC<SellTodayCardProps> = ({ sellToday, metrics, start, end, chosenEnd, timeWeighted }) => {
  if (!sellToday) {
    return (
      <section className="rounded-xl border border-line/50 bg-surface p-5 text-sm text-tx-2 shadow-sm sm:p-6">
        산 것이 없어 손에 쥐는 돈을 내지 않음
      </section>
    );
  }
  const past = chosenEnd && chosenEnd < getTodayString();
  const gap = indexGap(sellToday);
  const mdd = metrics?.mdd;
  const taxed = sellToday.capitalGainsTax != null;

  return (
    <section aria-label="결과 요약" className="rounded-xl border border-line/50 bg-surface p-5 shadow-sm sm:p-6">
      <h3 className="text-sm font-medium text-tx-2">{past ? `${end ?? chosenEnd}에` : '오늘'} 다 팔면 손에 쥐는 돈</h3>
      <p className="mt-1 break-words text-3xl font-bold tabular-nums text-tx-1 sm:text-[40px] sm:leading-tight">
        {formatKrw(sellToday.amountKrw)}
      </p>
      <p className="mt-1 text-sm text-tx-2 [word-break:keep-all]">
        {formatReadableWon(sellToday.investedKrw)} 넣고{start && end && ` ${spanText(start, end)}`} ·{' '}
        {taxed ? '세금 뗀 뒤' : '양도세 계산 끔'}{' '}
        <span data-testid="backtest-return-rate" className={`font-semibold ${signedClass(sellToday.returnPercent)}`}>
          {formatSigned(sellToday.returnPercent, formatPercent)}
        </span>
      </p>
      <dl className="mt-5 grid grid-cols-1 sm:grid-cols-3 sm:gap-4 sm:border-t sm:border-line/50 sm:pt-5">
        <Cell
          label="연평균"
          value={formatSigned(sellToday.cagr, formatPercent)}
          valueClassName={signedClass(sellToday.cagr)}
          note={hasValue(sellToday.cagr) ? (taxed ? '세금 뗀 뒤' : '양도세 빼지 않음') : emptyCagrReason(metrics, timeWeighted)}
        />
        <Cell
          label="최대 낙폭"
          value={hasValue(mdd) ? formatPercent(mdd) : NO_VALUE}
          valueClassName={signedClass(mdd)}
          note={drawdownNote(metrics)}
        />
        <Cell
          label="지수 대비"
          value={gap ? `${gap.yearly ? '연 ' : ''}${formatSigned(gap.gap, formatPoint)}` : NO_VALUE}
          valueClassName={signedClass(gap?.gap)}
          note={gap?.note ?? '지수 시세를 받지 못해 견주지 않음'}
        />
      </dl>
    </section>
  );
};
