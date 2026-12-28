import React from 'react';
import type { StrategyResponse } from '../../../services/api';
import { CurrencyToggle, type MetricCurrency } from './CurrencyToggle';
import { AssetChart } from './AssetChart';
import { ChartTabs } from './ChartTabs';
import { DrawdownChart } from './DrawdownChart';
import { MonthlyReturnsTable } from './MonthlyReturnsTable';
import type { Deposit } from './assetSeries';
import { pickMetrics } from './resultValues';
import { SellTodayCard } from './SellTodayCard';
import { YearEndComparisonCard } from './YearEndComparisonCard';

interface ResultOverviewProps {
  result: Pick<StrategyResponse, 'sellToday' | 'capitalGainsTax' | 'metricsKrw' | 'metricsUsd' | 'dailyValues'>;
  // 결과의 첫날 · 평가일
  start?: string | null;
  end?: string | null;
  // 실행할 때 고른 끝 날짜(비우면 오늘)
  chosenEnd?: string;
  // 자산 추이의 누적 투자금 · 매수 점
  deposits: Deposit[];
  currency: MetricCurrency;
  onCurrencyChange: (currency: MetricCurrency) => void;
  // 입금을 뺀 시간가중 지표(적립식 · 조건부 · 포트폴리오)
  timeWeighted?: boolean;
  // 연말 비교 아래 · 차트 위에 둘 카드
  belowCards?: React.ReactNode;
  // 자산 추이 · 낙폭 · 월별 수익률 뒤에 더할 탭
  chartTabs?: { key: string; label: string; render: () => React.ReactNode }[];
}

// 결과 위쪽: 손에 쥐는 돈 카드 · 연말 공제 비교(+ 아래 카드) · 세금 떼기 전 차트 탭
export const ResultOverview: React.FC<ResultOverviewProps> = ({
  result,
  start,
  end,
  chosenEnd,
  deposits,
  currency,
  onCurrencyChange,
  timeWeighted,
  belowCards,
  chartTabs = [],
}) => {
  const { metrics, hasMetrics } = pickMetrics(result, currency);
  const assetCurrency = hasMetrics ? currency : 'KRW';
  const paidTax = (result.capitalGainsTax?.paidTaxKrw ?? 0) > 0;

  return (
    <div className="space-y-4">
      <SellTodayCard
        sellToday={result.sellToday}
        metrics={result.metricsKrw}
        start={start}
        end={end}
        chosenEnd={chosenEnd}
        timeWeighted={timeWeighted}
      />
      <YearEndComparisonCard sellToday={result.sellToday} />
      {belowCards}
      <div className="flex flex-wrap items-center justify-between gap-2 pt-1">
        <span className="text-sm text-tx-2">차트 · 위험 지표는 세금 떼기 전{paidTax && '(이미 낸 양도세는 뺌)'}</span>
        {hasMetrics && <CurrencyToggle value={currency} onChange={onCurrencyChange} />}
      </div>
      <ChartTabs
        label="결과 차트"
        resetKey={result}
        tabs={[
          {
            key: 'asset',
            label: '자산 추이',
            render: () => <AssetChart dailyValues={result.dailyValues} deposits={deposits} currency={assetCurrency} />,
          },
          {
            key: 'drawdown',
            label: '낙폭',
            render: () => <DrawdownChart dailyValues={result.dailyValues} currency={assetCurrency} metrics={metrics} />,
          },
          {
            key: 'monthly',
            label: '월별 수익률',
            render: () => <MonthlyReturnsTable returns={metrics?.monthlyReturns} />,
          },
          ...chartTabs,
        ]}
      />
    </div>
  );
};
