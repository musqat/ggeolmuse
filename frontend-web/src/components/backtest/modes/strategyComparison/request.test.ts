import { describe, it, expect } from 'vitest'
import { buildStrategyComparisonRequest, type StrategyComparisonValues } from './request'
import { PLAIN_OPTIONS } from '../../testOptions'

const ctx = { today: '2026-10-08' }

const chip = (id: string, type: 'SIMPLE' | 'DCA' | 'CONDITIONAL_PURCHASE', params = {}, name?: string) => ({
  id,
  type,
  name: name ?? { SIMPLE: '단순 매수', DCA: '적립식', CONDITIONAL_PURCHASE: '조건부 매수' }[type],
  params,
})

const values: StrategyComparisonValues = {
  ...PLAIN_OPTIONS,
  symbol: 'AAPL',
  startDate: '2023-01-01',
  endDate: '2026-10-08',
  investment: '1000000',
  chips: [chip('s1', 'SIMPLE'), chip('s2', 'DCA')],
}

describe('buildStrategyComparisonRequest', () => {
  it('연말 정리를 켜도 전략 비교 요청에는 싣지 않는다', () => {
    expect(buildStrategyComparisonRequest({ ...values, capitalGainsTax: true, yearEndHarvest: true }, ctx)).not.toHaveProperty(
      'request.yearEndHarvest'
    )
  })
  it('고른 순서대로 카탈로그 변환을 거친 전략을 보내고 원금은 요청 금액 하나로 보낸다', () => {
    expect(buildStrategyComparisonRequest(values, ctx)).toStrictEqual({
      symbol: 'AAPL',
      startDate: '2023-01-01',
      endDate: '2026-10-08',
      investmentAmount: 1000000,
      strategies: [
        { strategyType: 'SIMPLE', name: 'SIMPLE', purchaseDate: '2023-01-01' },
        {
          strategyType: 'DCA',
          name: 'DCA',
          amountPerPurchase: 100000,
          frequency: 'MONTHLY',
          purchaseDay: 1,
          investmentInterval: 1,
        },
      ],
      reinvestDividends: false,
      tradingFeeRate: 0,
      slippageRate: 0.001,
      dividendTaxRate: 0,
      capitalGainsTax: false,
      periodEnd: 'HOLD',
    })
  })

  it('조건부 매수에 익절 · 손절이 있어도 배당 재투자는 고른 대로 보낸다', () => {
    const selling = buildStrategyComparisonRequest(
      {
        ...values,
        reinvestDividends: true,
        chips: [chip('s1', 'SIMPLE'), chip('s3', 'CONDITIONAL_PURCHASE', { takeProfit: '20' })],
      },
      ctx
    )
    expect(selling).toMatchObject({ reinvestDividends: true, strategies: [{}, { takeProfitRate: 0.2 }] })
  })

  it('종료일이 비면 오늘로 채운다', () => {
    expect(buildStrategyComparisonRequest({ ...values, endDate: '' }, ctx)).toMatchObject({ endDate: '2026-10-08' })
  })

  it('칩마다 저장한 설정을 쓴다', () => {
    const built = buildStrategyComparisonRequest(
      {
        ...values,
        chips: [
          chip('s2', 'DCA', { amountPerPurchase: '200000', cadence: 'MONTHS', months: '3', firstPurchaseDate: '2023-01-15' }),
          chip('s3', 'CONDITIONAL_PURCHASE', { amountPerPurchase: '300000', dropPercentage: '3', maxPurchases: '2' }),
        ],
      },
      ctx
    )
    expect(built).toMatchObject({
      strategies: [
        { amountPerPurchase: 200000, frequency: 'MONTHLY', firstPurchaseDate: '2023-01-15', purchaseDay: 15, investmentInterval: 3 },
        { amountPerPurchase: 300000, dropPercentage: 0.03, maxPurchases: 2 },
      ],
    })
  })

  it('같은 종류 칩이 여럿이면 첫 칩은 종류 이름, 다음 칩은 칩 이름으로 보낸다', () => {
    const built = buildStrategyComparisonRequest(
      {
        ...values,
        chips: [chip('s2', 'DCA'), chip('s4', 'DCA', { cadence: 'WEEKLY' }, '적립식 2'), chip('s5', 'SIMPLE')],
      },
      ctx
    )
    expect(built).toMatchObject({
      strategies: [
        { strategyType: 'DCA', name: 'DCA' },
        { strategyType: 'DCA', name: '적립식 2', frequency: 'WEEKLY' },
        { strategyType: 'SIMPLE', name: 'SIMPLE' },
      ],
    })
  })

  it('수동 환율이면 두 환율을 숫자로 넣는다', () => {
    expect(buildStrategyComparisonRequest({ ...values, fxMode: 'manual' }, ctx)).toMatchObject({ purchaseFxRate: 1300, currentFxRate: 1350 })
  })

  it.each([
    [{ chips: [chip('s1', 'SIMPLE')] }],
    [{ endDate: '2023-01-01' }],
    [{ startDate: '2026-10-08', endDate: '' }],
    [{ investment: '' }],
    [{ investment: '0' }],
    [{ chips: [chip('s1', 'SIMPLE'), chip('s2', 'DCA', { cadence: 'MONTHS', months: '0' })] }],
    [{ chips: [chip('s1', 'SIMPLE'), chip('s4', 'DCA', { cadence: 'MONTHS', months: '0' }, '적립식 2')] }],
    [{ investment: '50000' }],
    [
      { endDate: '', chips: [chip('s1', 'SIMPLE'), chip('s2', 'DCA', { firstPurchaseDate: '2026-10-09' })] },
    ],
    [
      { endDate: '2025-06-30', chips: [chip('s1', 'SIMPLE'), chip('s2', 'DCA', { firstPurchaseDate: '2025-07-01' })] },
    ],
  ])('%o 는 막는다', (patch) => {
    expect(buildStrategyComparisonRequest({ ...values, ...patch }, ctx)).toBeNull()
  })
})
