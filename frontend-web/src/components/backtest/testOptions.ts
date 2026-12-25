import type { BacktestOptions } from './shared/backtestOptions'

// 수수료 · 세금 없이 슬리피지만 있고 환율이 자동인 세부 설정
export const PLAIN_OPTIONS: BacktestOptions = {
  periodEnd: 'HOLD',
  reinvestDividends: false,
  tradingFeeRate: '0',
  slippageRate: '0.1',
  dividendTax: false,
  capitalGainsTax: false,
  taxSale: 'NONE',
  yearEndHarvest: false,
  fxMode: 'auto',
  manualPurchaseFxRate: '1300',
  manualCurrentFxRate: '1350',
}
