import React from 'react';
import type { StrategyResponse } from '../../../services/api';
import type { MetricCurrency } from './CurrencyToggle';
import { DetailSection } from './DetailSection';
import { PeriodReturns } from './PeriodReturns';
import { ProfitBreakdownList } from './ProfitBreakdownList';
import { ResultFold } from './ResultFold';
import { RelativeTable, RiskTable } from './RiskTable';
import { TaxYearTable } from './TaxYearTable';
import { detailMeta, pickMetrics } from './resultValues';

interface ResultDetailProps {
  result: Pick<StrategyResponse, 'sellToday' | 'metricsKrw' | 'metricsUsd'>;
  currency: MetricCurrency;
  // 입금을 뺀 시간가중 지표
  timeWeighted?: boolean;
  // 현금이 모자랄 때 주식을 팔지 고르는 결과
  sellsForTax?: boolean;
  // 맨 아래 체결 조건 칸
  children?: React.ReactNode;
}

// 결과 아래 접는 "자세히": 수익 분해 → 위험 → 지수와의 관계 → 기간별 수익률 → 연도별 양도세 → 체결 조건
export const ResultDetail: React.FC<ResultDetailProps> = ({ result, currency, timeWeighted, sellsForTax = false, children }) => {
  const { metrics } = pickMetrics(result, currency);
  const { sellToday } = result;
  const krw = currency === 'KRW';
  const index = sellToday?.index;
  const indexMetrics = krw ? index?.metricsKrw : index?.metricsUsd;
  const relative = krw ? index?.relativeKrw : index?.relativeUsd;
  // 연평균은 모두 판 뒤 값(원화는 맨 위 카드와 같은 값)
  const taxed = krw && sellToday?.capitalGainsTax != null;
  const soldCagr = krw ? sellToday?.cagr : sellToday?.cagrUsd;
  const mine = metrics && soldCagr !== undefined ? { ...metrics, cagr: soldCagr } : metrics;
  const market = krw && indexMetrics ? { ...indexMetrics, cagr: index?.cagr } : indexMetrics;
  const tax = sellToday?.capitalGainsTax;

  return (
    <ResultFold title="자세히" meta={detailMeta(metrics)}>
      <div className="grid grid-cols-1 gap-x-10 gap-y-8 lg:grid-cols-2">
        {sellToday && <ProfitBreakdownList sellToday={sellToday} />}
        <DetailSection title="위험">
          <RiskTable mine={mine} index={market} />
          <p className="pt-2 text-xs text-tx-2 [word-break:keep-all]">
            {taxed ? '연평균은 세금 뗀 뒤, 나머지는 날마다 가치(세금 떼기 전)로 셈' : '연평균은 모두 판 뒤, 나머지는 날마다 가치로 셈(세금 떼기 전)'}
            {timeWeighted && ' · 입금을 뺀 시간가중 수익률'}
          </p>
        </DetailSection>
        {relative && (
          <DetailSection title="지수와의 관계">
            <RelativeTable relative={relative} />
          </DetailSection>
        )}
        <DetailSection title="기간별 수익률">
          <PeriodReturns metrics={metrics} />
        </DetailSection>
      </div>
      {tax && (
        <DetailSection title="연도별 양도세">
          <TaxYearTable years={tax.years} />
          <p className="pt-2 text-xs text-tx-2 [word-break:keep-all]">
            평가일에 모두 판다고 보고, 결제된 해마다 원화 실현 이익에서 250만원까지 공제하고 22%(연말 마지막 거래일 무렵 판 몫은
            다음 해) · 다음 해 5월 첫 거래일에 현금에서 냄(모자라면{' '}
            {sellsForTax ? '정한 대로 주식을 팔거나 현금이 생길 때' : '현금이 생길 때'})
          </p>
        </DetailSection>
      )}
      {children}
    </ResultFold>
  );
};
