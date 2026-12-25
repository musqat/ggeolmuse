import { describe, it, expect } from 'vitest'
import { buildConditionalRequest, type ConditionalValues } from './request'
import { PLAIN_OPTIONS } from '../../testOptions'

const ctx = { today: '2026-10-08' }

const values: ConditionalValues = {
  ...PLAIN_OPTIONS,
  startDate: '2023-01-01',
  endDate: '',
  amountPerPurchase: '100000',
  unit: 'AMOUNT',
  shares: '1',
  totalInvestment: '1000000',
  maxPurchases: '',
  direction: 'DROP',
  dropPercentage: '5',
  takeProfit: '',
  stopLoss: '',
}

const base = {
  symbol: 'AAPL',
  startDate: '2023-01-01',
  endDate: '2026-10-08',
  direction: 'DROP',
  dropPercentage: 0.05,
  reinvestDividends: false,
  tradingFeeRate: 0,
  slippageRate: 0.001,
  dividendTaxRate: 0,
  capitalGainsTax: false,
  periodEnd: 'HOLD',
}

describe('buildConditionalRequest', () => {
  it('양도세 · 연말 정리를 둘 다 켰을 때만 yearEndHarvest 를 싣는다', () => {
    expect(buildConditionalRequest({ ...values, capitalGainsTax: true, yearEndHarvest: true }, 'AAPL', ctx)).toMatchObject({ capitalGainsTax: true, yearEndHarvest: true })
    expect(buildConditionalRequest({ ...values, capitalGainsTax: false, yearEndHarvest: true }, 'AAPL', ctx)).not.toHaveProperty('yearEndHarvest')
    expect(buildConditionalRequest({ ...values, capitalGainsTax: true, yearEndHarvest: false }, 'AAPL', ctx)).not.toHaveProperty('yearEndHarvest')
  })
  it('양도세를 켜고 현금이 모자랄 때 팔아 내기를 고르면 taxSale 로 싣고, 양도세를 끄면 싣지 않는다', () => {
    expect(buildConditionalRequest({ ...values, capitalGainsTax: true, taxSale: 'SELL' }, 'AAPL', ctx)).toMatchObject({ capitalGainsTax: true, taxSale: 'SELL' })
    expect(buildConditionalRequest({ ...values, capitalGainsTax: false, taxSale: 'SELL' }, 'AAPL', ctx)).not.toHaveProperty('taxSale')
    expect(buildConditionalRequest({ ...values, capitalGainsTax: true }, 'AAPL', ctx)).not.toHaveProperty('taxSale')
  })

  it('회당 금액 · 예산을 보내고 비운 최대 횟수는 싣지 않는다', () => {
    expect(buildConditionalRequest(values, 'AAPL', ctx)).toStrictEqual({ ...base, amountPerPurchase: 100000, totalInvestment: 1000000 })
  })

  it('예산을 비우면 싣지 않고 최대 횟수만 보낸다', () => {
    expect(buildConditionalRequest({ ...values, totalInvestment: '', maxPurchases: '20' }, 'AAPL', ctx)).toStrictEqual({ ...base, amountPerPurchase: 100000, maxPurchases: 20 })
  })

  it('예산 · 최대 횟수를 모두 비우면 회당 금액만 보낸다', () => {
    expect(buildConditionalRequest({ ...values, totalInvestment: ' ' }, 'AAPL', ctx)).toStrictEqual({ ...base, amountPerPurchase: 100000 })
  })

  it('주식 수 단위면 회당 금액 칸은 보지 않고 회당 주식 수를 보낸다', () => {
    expect(
      buildConditionalRequest({ ...values, unit: 'SHARES', shares: '2', amountPerPurchase: '2000000' }, 'AAPL', ctx)
    ).toStrictEqual({ ...base, sharesPerPurchase: 2, totalInvestment: 1000000 })
  })

  it.each(['0', '-1', '1.5', '1000001'])('회당 주식 수 %o 는 막는다', (shares) => {
    expect(buildConditionalRequest({ ...values, unit: 'SHARES', shares }, 'AAPL', ctx)).toBeNull()
  })

  it('수동 환율이면 두 환율을 숫자로 넣는다', () => {
    expect(buildConditionalRequest({ ...values, fxMode: 'manual' }, 'AAPL', ctx)).toMatchObject({ purchaseFxRate: 1300, currentFxRate: 1350 })
  })

  it.each([
    [{ amountPerPurchase: '' }],
    [{ amountPerPurchase: '0' }],
    [{ totalInvestment: '0' }],
    [{ amountPerPurchase: '2000000' }],
    [{ maxPurchases: '0' }],
    [{ maxPurchases: '2.5' }],
    [{ dropPercentage: '101' }],
    [{ endDate: '2022-01-01' }],
  ])('%o 는 막는다', (patch) => {
    expect(buildConditionalRequest({ ...values, ...patch }, 'AAPL', ctx)).toBeNull()
  })

  it('익절 · 손절을 비우면 두 칸을 싣지 않는다', () => {
    const built = buildConditionalRequest(values, 'AAPL', ctx)
    expect(built).not.toHaveProperty('takeProfitRate')
    expect(built).not.toHaveProperty('stopLossRate')
  })

  it('익절 · 손절은 퍼센트를 비율로 바꿔 싣고, 함께 못 쓰는 배당 재투자는 끈다', () => {
    expect(buildConditionalRequest({ ...values, takeProfit: '20', stopLoss: '10', reinvestDividends: true }, 'AAPL', ctx))
      .toMatchObject({ takeProfitRate: 0.2, stopLossRate: 0.1, reinvestDividends: false })
  })

  it('트레일링 스탑은 하락 · 팔 퍼센트를 비율로 싣고, 하락만 적어도 함께 못 쓰는 배당 재투자는 끈다', () => {
    expect(
      buildConditionalRequest({ ...values, trailingStop: '10', trailingSell: '50', reinvestDividends: true }, 'AAPL', ctx)
    ).toMatchObject({ trailingStopRate: 0.1, trailingSellRate: 0.5, reinvestDividends: false })
    expect(buildConditionalRequest({ ...values, trailingStop: '10', reinvestDividends: true }, 'AAPL', ctx)).toMatchObject({ trailingStopRate: 0.1, reinvestDividends: false })
    const off = buildConditionalRequest({ ...values, reinvestDividends: true }, 'AAPL', ctx)
    expect(off).toMatchObject({ reinvestDividends: true })
    expect(off).not.toHaveProperty('trailingStopRate')
  })

  it.each([
    [{ trailingStop: '100' }],
    [{ trailingSell: '50' }],
  ])('트레일링 스탑 %o 는 막는다', (patch) => {
    expect(buildConditionalRequest({ ...values, ...patch }, 'AAPL', ctx)).toBeNull()
  })

  it('부분 익절 단계는 수익률 · 팔 퍼센트를 비율로 싣고, 함께 못 쓰는 배당 재투자는 끈다', () => {
    const partialTakeProfits = [
      { gain: '20', sell: '25' },
      { gain: '50', sell: '100' },
    ]
    expect(buildConditionalRequest({ ...values, partialTakeProfits, reinvestDividends: true }, 'AAPL', ctx)).toMatchObject({
      partialTakeProfits: [
        { gainRate: 0.2, sellRate: 0.25 },
        { gainRate: 0.5, sellRate: 1 },
      ],
      reinvestDividends: false,
    })
    const off = buildConditionalRequest({ ...values, partialTakeProfits: [], reinvestDividends: true }, 'AAPL', ctx)
    expect(off).toMatchObject({ reinvestDividends: true })
    expect(off).not.toHaveProperty('partialTakeProfits')
  })

  it('부분 익절 수익률이 앞 단계보다 크지 않으면 막는다', () => {
    const partialTakeProfits = [
      { gain: '20', sell: '25' },
      { gain: '20', sell: '25' },
    ]
    expect(buildConditionalRequest({ ...values, partialTakeProfits }, 'AAPL', ctx)).toBeNull()
  })

  it.each([
    [{ takeProfit: '0' }],
    [{ stopLoss: '100' }],
    [{ stopLoss: '-1' }],
  ])('익절 · 손절 %o 는 막는다', (patch) => {
    expect(buildConditionalRequest({ ...values, ...patch }, 'AAPL', ctx)).toBeNull()
  })

  it('고른 방향을 싣고, 비율 검사 문구는 그 방향의 이름으로 보인다', () => {
    const built = buildConditionalRequest({ ...values, direction: 'RISE' }, 'AAPL', ctx)
    expect(built?.direction).toBe('RISE')

    expect(buildConditionalRequest({ ...values, direction: 'RISE', dropPercentage: '101' }, 'AAPL', ctx)).toBeNull()
    expect(buildConditionalRequest({ ...values, direction: 'BOTH', dropPercentage: '0' }, 'AAPL', ctx)).toBeNull()
  })
})
