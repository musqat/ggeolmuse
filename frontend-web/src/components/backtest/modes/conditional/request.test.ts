import { describe, it, expect } from 'vitest'
import { buildConditionalRequest, type ConditionalValues } from './request'

const ctx = { today: '2026-10-08' }

const values: ConditionalValues = {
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
  reinvestDividends: false,
  tradingFeeRate: '0',
  slippageRate: '0.1',
  dividendTax: false,
  capitalGainsTax: false,
  periodEnd: 'HOLD',
  fxMode: 'auto',
  manualPurchaseFxRate: '1300',
  manualCurrentFxRate: '1350',
  taxSale: 'NONE',
  yearEndHarvest: false,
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
    expect(buildConditionalRequest({ ...values, capitalGainsTax: true, yearEndHarvest: true }, 'AAPL', ctx)).toMatchObject({
      request: { capitalGainsTax: true, yearEndHarvest: true },
    })
    expect(buildConditionalRequest({ ...values, capitalGainsTax: false, yearEndHarvest: true }, 'AAPL', ctx)).not.toHaveProperty('request.yearEndHarvest')
    expect(buildConditionalRequest({ ...values, capitalGainsTax: true, yearEndHarvest: false }, 'AAPL', ctx)).not.toHaveProperty('request.yearEndHarvest')
  })
  it('양도세를 켜고 현금이 모자랄 때 팔아 내기를 고르면 taxSale 로 싣고, 양도세를 끄면 싣지 않는다', () => {
    expect(buildConditionalRequest({ ...values, capitalGainsTax: true, taxSale: 'SELL' }, 'AAPL', ctx)).toMatchObject({
      request: { capitalGainsTax: true, taxSale: 'SELL' },
    })
    expect(buildConditionalRequest({ ...values, capitalGainsTax: false, taxSale: 'SELL' }, 'AAPL', ctx)).not.toHaveProperty('request.taxSale')
    expect(buildConditionalRequest({ ...values, capitalGainsTax: true }, 'AAPL', ctx)).not.toHaveProperty('request.taxSale')
  })

  it('회당 금액 · 예산을 보내고 비운 최대 횟수는 싣지 않는다', () => {
    expect(buildConditionalRequest(values, 'AAPL', ctx)).toStrictEqual({
      request: { ...base, amountPerPurchase: 100000, totalInvestment: 1000000 },
    })
  })

  it('예산을 비우면 싣지 않고 최대 횟수만 보낸다', () => {
    expect(buildConditionalRequest({ ...values, totalInvestment: '', maxPurchases: '20' }, 'AAPL', ctx)).toStrictEqual({
      request: { ...base, amountPerPurchase: 100000, maxPurchases: 20 },
    })
  })

  it('예산 · 최대 횟수를 모두 비우면 회당 금액만 보낸다', () => {
    expect(buildConditionalRequest({ ...values, totalInvestment: ' ' }, 'AAPL', ctx)).toStrictEqual({
      request: { ...base, amountPerPurchase: 100000 },
    })
  })

  it('주식 수 단위면 회당 금액 칸은 보지 않고 회당 주식 수를 보낸다', () => {
    expect(
      buildConditionalRequest({ ...values, unit: 'SHARES', shares: '2', amountPerPurchase: '2000000' }, 'AAPL', ctx)
    ).toStrictEqual({
      request: { ...base, sharesPerPurchase: 2, totalInvestment: 1000000 },
    })
  })

  it.each(['0', '-1', '1.5', '1000001'])('회당 주식 수 %o 는 막는다', (shares) => {
    expect(buildConditionalRequest({ ...values, unit: 'SHARES', shares }, 'AAPL', ctx)).toEqual({
      error: '회당 주식 수는 1 ~ 1,000,000 사이의 정수로 입력해주세요.',
    })
  })

  it('수동 환율이면 두 환율을 숫자로 넣는다', () => {
    expect(buildConditionalRequest({ ...values, fxMode: 'manual' }, 'AAPL', ctx)).toMatchObject({
      request: { purchaseFxRate: 1300, currentFxRate: 1350 },
    })
  })

  it.each([
    [{ amountPerPurchase: '' }, '올바른 회당 금액을 입력해주세요.'],
    [{ amountPerPurchase: '0' }, '올바른 회당 금액을 입력해주세요.'],
    [{ totalInvestment: '0' }, '예산은 비우거나 0보다 크게 입력해주세요.'],
    [{ amountPerPurchase: '2000000' }, '회당 금액이 예산보다 큽니다.'],
    [{ maxPurchases: '0' }, '최대 횟수는 비우거나 1 이상의 정수로 입력해주세요.'],
    [{ maxPurchases: '2.5' }, '최대 횟수는 비우거나 1 이상의 정수로 입력해주세요.'],
    [{ dropPercentage: '101' }, '하락률은 0~100 사이여야 합니다.'],
    [{ endDate: '2022-01-01' }, '시작일은 종료일보다 빠른 날짜여야 합니다.'],
  ])('%o 는 막는다', (patch, error) => {
    expect(buildConditionalRequest({ ...values, ...patch }, 'AAPL', ctx)).toEqual({ error })
  })

  it('익절 · 손절을 비우면 두 칸을 싣지 않는다', () => {
    const built = buildConditionalRequest(values, 'AAPL', ctx)
    expect('request' in built && 'takeProfitRate' in built.request).toBe(false)
    expect('request' in built && 'stopLossRate' in built.request).toBe(false)
  })

  it('익절 · 손절은 퍼센트를 비율로 바꿔 싣고, 함께 못 쓰는 배당 재투자는 끈다', () => {
    expect(buildConditionalRequest({ ...values, takeProfit: '20', stopLoss: '10', reinvestDividends: true }, 'AAPL', ctx))
      .toMatchObject({ request: { takeProfitRate: 0.2, stopLossRate: 0.1, reinvestDividends: false } })
  })

  it('트레일링 스탑은 하락 · 팔 퍼센트를 비율로 싣고, 하락만 적어도 함께 못 쓰는 배당 재투자는 끈다', () => {
    expect(
      buildConditionalRequest({ ...values, trailingStop: '10', trailingSell: '50', reinvestDividends: true }, 'AAPL', ctx)
    ).toMatchObject({ request: { trailingStopRate: 0.1, trailingSellRate: 0.5, reinvestDividends: false } })
    expect(buildConditionalRequest({ ...values, trailingStop: '10', reinvestDividends: true }, 'AAPL', ctx)).toMatchObject({
      request: { trailingStopRate: 0.1, reinvestDividends: false },
    })
    const off = buildConditionalRequest({ ...values, reinvestDividends: true }, 'AAPL', ctx)
    expect('request' in off && off.request).toMatchObject({ reinvestDividends: true })
    expect('request' in off && 'trailingStopRate' in off.request).toBe(false)
  })

  it.each([
    [{ trailingStop: '100' }, '고점 대비 하락 비율은 0보다 크고 100보다 작아야 합니다.'],
    [{ trailingSell: '50' }, '고점 대비 하락 때 팔 비율은 하락 비율과 함께 입력해주세요.'],
  ])('트레일링 스탑 %o 는 막는다', (patch, error) => {
    expect(buildConditionalRequest({ ...values, ...patch }, 'AAPL', ctx)).toEqual({ error })
  })

  it('부분 익절 단계는 수익률 · 팔 퍼센트를 비율로 싣고, 함께 못 쓰는 배당 재투자는 끈다', () => {
    const partialTakeProfits = [
      { gain: '20', sell: '25' },
      { gain: '50', sell: '100' },
    ]
    expect(buildConditionalRequest({ ...values, partialTakeProfits, reinvestDividends: true }, 'AAPL', ctx)).toMatchObject({
      request: {
        partialTakeProfits: [
          { gainRate: 0.2, sellRate: 0.25 },
          { gainRate: 0.5, sellRate: 1 },
        ],
        reinvestDividends: false,
      },
    })
    const off = buildConditionalRequest({ ...values, partialTakeProfits: [], reinvestDividends: true }, 'AAPL', ctx)
    expect('request' in off && off.request).toMatchObject({ reinvestDividends: true })
    expect('request' in off && 'partialTakeProfits' in off.request).toBe(false)
  })

  it('부분 익절 수익률이 앞 단계보다 크지 않으면 막는다', () => {
    const partialTakeProfits = [
      { gain: '20', sell: '25' },
      { gain: '20', sell: '25' },
    ]
    expect(buildConditionalRequest({ ...values, partialTakeProfits }, 'AAPL', ctx)).toEqual({
      error: '부분 익절 2단계 수익률은 0보다 크고 앞 단계보다 커야 합니다.',
    })
  })

  it.each([
    [{ takeProfit: '0' }, '익절 비율은 0보다 커야 합니다.'],
    [{ stopLoss: '100' }, '손절 비율은 0보다 크고 100보다 작아야 합니다.'],
    [{ stopLoss: '-1' }, '손절 비율은 0보다 크고 100보다 작아야 합니다.'],
  ])('익절 · 손절 %o 는 막는다', (patch, error) => {
    expect(buildConditionalRequest({ ...values, ...patch }, 'AAPL', ctx)).toEqual({ error })
  })

  it('고른 방향을 싣고, 비율 검사 문구는 그 방향의 이름으로 보인다', () => {
    const built = buildConditionalRequest({ ...values, direction: 'RISE' }, 'AAPL', ctx)
    expect('request' in built && built.request.direction).toBe('RISE')

    expect(buildConditionalRequest({ ...values, direction: 'RISE', dropPercentage: '101' }, 'AAPL', ctx)).toEqual({
      error: '상승률은 0~100 사이여야 합니다.',
    })
    expect(buildConditionalRequest({ ...values, direction: 'BOTH', dropPercentage: '0' }, 'AAPL', ctx)).toEqual({
      error: '변동률은 0~100 사이여야 합니다.',
    })
  })
})
