import React, { useMemo, useState } from 'react';
import type { PortfolioBacktestResponse } from '../../../../services/api';
import type { MetricCurrency } from '../CurrencyToggle';
import { DefaultFxNotice } from '../DefaultFxNotice';
import { DividendUnavailableNotice } from '../DividendUnavailableNotice';
import { EarlierPriceNotice } from '../EarlierPriceNotice';
import { strategyDeposits } from '../assetSeries';
import { ResultOverview } from '../ResultOverview';
import { ResultFold } from '../ResultFold';
import { CapitalGainsTaxFold } from '../CapitalGainsTaxFold';
import { PortfolioAssetTable } from './PortfolioAssetTable';
import { PortfolioTradeCards } from './PortfolioTradeCards';
import { PortfolioTrades } from './PortfolioTrades';

interface PortfolioResultProps {
  result: PortfolioBacktestResponse;
  // 실행할 때 고른 끝 날짜(비우면 오늘)
  endDate?: string;
}

// 포트폴리오 결과: 손에 쥐는 돈 · 합친 차트 탭 · 종목별 표, 판 것(연말 정리 포함)이 있으면 매매 카드 줄 · 매매 내역 · 예상 양도세
export const PortfolioResult: React.FC<PortfolioResultProps> = ({ result, endDate }) => {
  const [currency, setCurrency] = useState<MetricCurrency>('KRW');
  const deposits = useMemo(() => strategyDeposits(result.transactions ?? []), [result.transactions]);
  const sold = (result.transactions ?? []).some((tx) => tx.shares < 0);
  const symbols = useMemo(() => result.assets.map((asset) => asset.symbol), [result.assets]);

  return (
    <div className="space-y-6">
      <DefaultFxNotice dates={result.defaultFxDates} />
      <DividendUnavailableNotice symbols={result.dividendUnavailableSymbols} />
      <EarlierPriceNotice prices={result.earlierPrices} />
      <ResultOverview
        result={result}
        start={result.startDate}
        end={result.endDate}
        chosenEnd={endDate}
        deposits={deposits}
        currency={currency}
        onCurrencyChange={setCurrency}
        timeWeighted
      />
      <PortfolioAssetTable result={result} />
      {sold && (
        <>
          <PortfolioTradeCards result={result} />
          <ResultFold title="매매 내역" meta={`거래 ${result.transactions.length}건`}>
            <PortfolioTrades transactions={result.transactions} symbols={symbols} />
          </ResultFold>
          {result.capitalGainsTax && <CapitalGainsTaxFold tax={result.capitalGainsTax} returnBasis="넣은 돈 기준" sellsForTax />}
        </>
      )}
    </div>
  );
};
