import React from 'react';
import type { SellToday } from '../../../services/api';
import { gainLossClass } from '../../../utils/gainLoss';
import { formatKrw, formatSigned } from '../../../utils/format';
import { DetailRow, DetailSection } from './DetailSection';

// 자세히 "수익 분해": 넣은 돈에서 주가 · 배당 · 환율을 더하고 매매 비용 · 양도세를 빼 손에 쥐는 돈까지
export const ProfitBreakdownList: React.FC<{ sellToday: SellToday }> = ({ sellToday }) => {
  const { breakdown, investedKrw, amountKrw, capitalGainsTax } = sellToday;
  const part = (label: string, value: number, last?: boolean) => (
    <DetailRow
      label={label}
      value={formatSigned(value, formatKrw)}
      valueClassName={`font-medium tabular-nums whitespace-nowrap ${gainLossClass(value) || 'text-tx-1'}`}
      last={last}
    />
  );
  return (
    <DetailSection title="수익 분해">
      <DetailRow label="넣은 돈" value={formatKrw(investedKrw)} valueClassName="font-medium tabular-nums text-tx-1" />
      {part('주가', breakdown.priceKrw)}
      {part('배당(배당세 뺌)', breakdown.dividendKrw)}
      {part('환율', breakdown.fxKrw)}
      {part('매매 비용(수수료 · 슬리피지)', -breakdown.costKrw)}
      {part(capitalGainsTax ? '양도세' : '양도세(계산 끔)', -breakdown.taxKrw)}
      <DetailRow label="손에 쥐는 돈" value={formatKrw(amountKrw)} valueClassName="font-bold tabular-nums text-tx-1" last />
    </DetailSection>
  );
};
