import type { SellToday } from '@/services/api';

// 1000만원을 5년 넣어 세금 · 비용을 뺀 1690만원을 쥐는 결과(지수보다 연 2.47%p 앞섬)
export const sellToday: SellToday = {
  investedKrw: 10000000,
  amountKrw: 16900000,
  returnPercent: 69,
  cagr: 11.07,
  cagrUsd: 9.42,
  breakdown: { priceKrw: 6608000, dividendKrw: 310000, fxKrw: 900000, costKrw: 76000, taxKrw: 842000 },
  capitalGainsTax: {
    years: [{ year: 2024, realizedGainKrw: 6327272, deductionKrw: 2500000, taxKrw: 842000, dueDate: null, paidKrw: 0 }],
    totalTaxKrw: 842000,
    paidTaxKrw: 0,
    unpaidTaxKrw: 842000,
    cashKrw: 17742000,
    stockKrw: 0,
    afterTaxValueKrw: 16900000,
    afterTaxReturnPercent: 69,
  },
  index: {
    symbol: 'SPY',
    amountKrw: 15100000,
    returnPercent: 51,
    cagr: 8.6,
    metricsKrw: { cagr: 9.3, mdd: -22.4, volatility: 15.2, sharpe: 0.52, sortino: 0.74, calmar: 0.42, longestDrawdownDays: 410 },
    metricsUsd: { cagr: 8.1, mdd: -25.1, volatility: 17.4, sharpe: 0.41, sortino: 0.6, calmar: 0.32, longestDrawdownDays: 488 },
    relativeKrw: { beta: 1.12, alpha: 2.4, correlation: 0.84, trackingError: 9.1, informationRatio: 0.42 },
    relativeUsd: { beta: 1.2, alpha: 2.1, correlation: 0.88, trackingError: 8.7, informationRatio: 0.38 },
  },
  yearEnd: {
    without: { taxKrw: 842000, costKrw: 76000, amountKrw: 16900000 },
    with: { taxKrw: 0, costKrw: 118000, amountKrw: 17700000 },
    gainKrw: 800000,
  },
};
