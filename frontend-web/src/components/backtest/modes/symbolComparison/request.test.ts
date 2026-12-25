import { describe, it, expect } from 'vitest'
import { buildSymbolComparisonRequest, type SymbolComparisonValues } from './request'
import { PLAIN_OPTIONS } from '../../testOptions'

const ctx = { today: '2026-10-08' }

const values: SymbolComparisonValues = {
  ...PLAIN_OPTIONS,
  symbols: ['AAPL', 'MSFT'],
  purchaseDate: '2023-01-01',
  saleDate: '',
  investment: '1000000',
}

describe('buildSymbolComparisonRequest', () => {
  it('매도일이 비면 오늘로 채운다', () => {
    expect(buildSymbolComparisonRequest(values, ctx)).toStrictEqual({
      symbols: ['AAPL', 'MSFT'],
      startDate: '2023-01-01',
      endDate: '2026-10-08',
      investmentAmount: 1000000,
      reinvestDividends: false,
      tradingFeeRate: 0,
      slippageRate: 0.001,
      dividendTaxRate: 0,
      capitalGainsTax: false,
      periodEnd: 'HOLD',
    })
  })

  it('수동 환율이면 두 환율을 숫자로 넣는다', () => {
    expect(buildSymbolComparisonRequest({ ...values, fxMode: 'manual' }, ctx)).toMatchObject({ purchaseFxRate: 1300, currentFxRate: 1350 })
  })

  it.each([
    [{ symbols: ['AAPL'] }],
    [{ investment: '' }],
    [{ saleDate: '2023-01-01' }],
    [{ purchaseDate: '2026-10-08' }],
  ])('%o 는 막는다', (patch) => {
    expect(buildSymbolComparisonRequest({ ...values, ...patch }, ctx)).toBeNull()
  })
})
