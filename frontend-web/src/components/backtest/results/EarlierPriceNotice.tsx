import React from 'react';
import type { EarlierPrice } from '../../../services/api';

// 종료일에 일봉이 없어 그 전 종가로 계산한 종목이 있을 때의 알림
export const EarlierPriceNotice: React.FC<{ prices?: EarlierPrice[] | null }> = ({ prices }) => {
  if (!prices || prices.length === 0) return null;
  return (
    <p role="note" className="text-sm text-warning bg-warning-soft/10 border border-warning-soft/40 rounded-lg px-3 py-2">
      종료일에 일봉이 없어 그 전 종가로 계산한 종목: {prices.map(({ symbol, date }) => `${symbol}(${date})`).join(' · ')}
    </p>
  );
};
