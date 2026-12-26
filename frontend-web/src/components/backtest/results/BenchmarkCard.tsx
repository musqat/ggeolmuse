import React from 'react';
import type { Benchmark } from '../../../services/api';
import { gainLossClass } from '../../../utils/gainLoss';
import { formatPercent, formatSigned } from '../../../utils/format';
import { percentOrDash } from './resultValues';

// 이름 · 큰 값 · 아래 작은 줄 한 칸
const Cell: React.FC<{ label: string; detail?: React.ReactNode; children: React.ReactNode }> = ({
  label,
  detail,
  children,
}) => (
  <div className="min-w-0">
    <dt className="text-sm font-medium text-tx-2">{label}</dt>
    <dd className="text-xl sm:text-2xl font-bold mt-1 break-words text-tx-1">{children}</dd>
    {detail && <dd className="text-xs text-tx-2 mt-1">{detail}</dd>}
  </div>
);

// 타이밍 전략 결과 옆 '그냥 들고 있었다면' 카드(보유 수익률 · 연평균 · 초과 연수익 · 시장 노출)
export const BenchmarkCard: React.FC<{ benchmark: Benchmark }> = ({ benchmark }) => (
  <section className="bg-surface rounded-xl shadow-sm border border-line/50 p-4 sm:p-5 space-y-4">
    <div className="flex flex-wrap items-baseline justify-between gap-x-3 gap-y-1">
      <h3 className="text-lg font-semibold text-tx-1">그냥 들고 있었다면</h3>
      <span className="text-sm text-tx-2">첫 거래일 종가에 사서 평가일까지 · 달러 · 세후 배당 포함</span>
    </div>
    <dl className="grid grid-cols-2 sm:grid-cols-4 gap-4">
      <Cell label="보유 수익률" detail={`최대 낙폭 ${percentOrDash(benchmark.mdd)}`}>
        <span className={gainLossClass(benchmark.totalReturnPercent) || undefined}>
          {formatSigned(benchmark.totalReturnPercent, formatPercent)}
        </span>
      </Cell>
      <Cell label="보유 연평균">{percentOrDash(benchmark.cagr)}</Cell>
      <Cell label="초과 연수익" detail="전략 연평균 − 보유 연평균">
        <span className={gainLossClass(benchmark.excessCagr) || undefined}>
          {formatSigned(benchmark.excessCagr, formatPercent)}
        </span>
      </Cell>
      <Cell label="시장 노출" detail="주식을 든 거래일 비율">
        {formatPercent(benchmark.exposurePercent)}
      </Cell>
    </dl>
  </section>
);
