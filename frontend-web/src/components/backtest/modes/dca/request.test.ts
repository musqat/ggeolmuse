import { describe, it, expect } from 'vitest'
import { buildDcaRequest, type DcaValues } from './request'
import { PLAIN_OPTIONS } from '../../testOptions'

const ctx = { today: '2026-10-08' }

const values: DcaValues = {
  ...PLAIN_OPTIONS,
  startDate: '2023-01-01',
  endDate: '',
  amountPerPurchase: '100000',
  unit: 'AMOUNT',
  shares: '1',
  cadence: 'MONTHLY',
  months: '3',
  firstPurchaseDate: '',
  firstPickedStart: '',
  budget: '',
}

describe('buildDcaRequest', () => {
  it('양도세 · 연말 정리를 둘 다 켰을 때만 yearEndHarvest 를 싣는다', () => {
    expect(buildDcaRequest({ ...values, capitalGainsTax: true, yearEndHarvest: true }, 'AAPL', ctx)).toMatchObject({ capitalGainsTax: true, yearEndHarvest: true })
    expect(buildDcaRequest({ ...values, capitalGainsTax: false, yearEndHarvest: true }, 'AAPL', ctx)).not.toHaveProperty('yearEndHarvest')
    expect(buildDcaRequest({ ...values, capitalGainsTax: true, yearEndHarvest: false }, 'AAPL', ctx)).not.toHaveProperty('yearEndHarvest')
  })
  it('종료일이 비면 오늘로 채우고, 첫 매수일이 비면 요청에서 빼고 시작일의 날짜를 매달 투자일로 보낸다', () => {
    expect(buildDcaRequest(values, 'AAPL', ctx)).toStrictEqual({
      symbol: 'AAPL',
      startDate: '2023-01-01',
      endDate: '2026-10-08',
      amountPerPurchase: 100000,
      frequency: 'MONTHLY',
      purchaseDay: 1,
      investmentInterval: 1,
      reinvestDividends: false,
      tradingFeeRate: 0,
      slippageRate: 0.001,
      dividendTaxRate: 0,
      capitalGainsTax: false,
      periodEnd: 'HOLD',
    })
  })

  it('N개월마다는 매달 주기에 개월 수를, 첫 매수일을 고르면 그 날짜와 그 날짜의 며칠을 보낸다', () => {
    const built = buildDcaRequest({ ...values, cadence: 'MONTHS', months: '3', firstPurchaseDate: '2023-01-31' }, 'AAPL', ctx)

    expect(built).toMatchObject({ frequency: 'MONTHLY', investmentInterval: 3, purchaseDay: 31, firstPurchaseDate: '2023-01-31' })
  })

  it.each([
    ['WEEKLY', 'WEEKLY'],
    ['DAILY', 'DAILY'],
  ] as const)('%s 는 투자일 · 개월 수 없이 주기만 보낸다', (cadence, frequency) => {
    const built = buildDcaRequest({ ...values, cadence, months: '', firstPurchaseDate: '2023-01-04' }, 'AAPL', ctx)

    expect(built).toMatchObject({ frequency, firstPurchaseDate: '2023-01-04' })
    expect(built).not.toHaveProperty('purchaseDay')
    expect(built).not.toHaveProperty('investmentInterval')
  })

  it('매주는 첫 매수일(비우면 시작일)이 주말이면 다음 월요일을 첫 매수일로 보낸다', () => {
    expect(buildDcaRequest({ ...values, cadence: 'WEEKLY' }, 'AAPL', ctx)).toMatchObject({ frequency: 'WEEKLY', firstPurchaseDate: '2023-01-02' })
    expect(buildDcaRequest({ ...values, cadence: 'WEEKLY', firstPurchaseDate: '2023-01-07' }, 'AAPL', ctx)).toMatchObject({ firstPurchaseDate: '2023-01-09' })
  })

  it('매주인데 다음 월요일이 종료일 뒤면 첫 매수일을 옮기지 않는다', () => {
    const built = buildDcaRequest({ ...values, cadence: 'WEEKLY', startDate: '2023-01-07', endDate: '2023-01-08' }, 'AAPL', ctx)

    expect(built).not.toHaveProperty('firstPurchaseDate')
  })

  it('수동 환율이면 두 환율을 숫자로 넣는다', () => {
    expect(buildDcaRequest({ ...values, fxMode: 'manual' }, 'AAPL', ctx)).toMatchObject({ purchaseFxRate: 1300, currentFxRate: 1350 })
  })

  it.each([
    [{ amountPerPurchase: '0' }],
    [{ cadence: 'MONTHS', months: '0' }],
    [{ cadence: 'MONTHS', months: '13' }],
    [{ cadence: 'MONTHS', months: '' }],
    [{ endDate: '2023-01-01' }],
    [{ unit: 'SHARES', budget: '0' }],
    [{ firstPurchaseDate: '2026-10-09' }],
  ] as [Partial<DcaValues>][])('%o 는 막는다', (patch) => {
    expect(buildDcaRequest({ ...values, ...patch }, 'AAPL', ctx)).toBeNull()
  })

  it('주식 수 단위면 회당 금액 대신 회당 주식 수를 보낸다', () => {
    const built = buildDcaRequest({ ...values, unit: 'SHARES', shares: '2', amountPerPurchase: '' }, 'AAPL', ctx)

    expect(built).toMatchObject({ sharesPerPurchase: 2, frequency: 'MONTHLY', purchaseDay: 1 })
    expect(built).not.toHaveProperty('amountPerPurchase')
  })

  it.each(['0', '2.5', 'abc', '1000001'])('회당 주식 수 %o 는 막는다', (shares) => {
    expect(buildDcaRequest({ ...values, unit: 'SHARES', shares }, 'AAPL', ctx)).toBeNull()
  })

  it('시작일이 바뀌면 고른 첫 매수일을 같은 며칠의 시작일 뒤 첫 날로 옮기고 매달 투자일은 고른 며칠로 보낸다', () => {
    const built = buildDcaRequest(
      { ...values, startDate: '2023-04-10', firstPurchaseDate: '2023-01-31', firstPickedStart: '2023-01-01' },
      'AAPL',
      ctx
    )

    expect(built).toMatchObject({ startDate: '2023-04-10', firstPurchaseDate: '2023-04-30', purchaseDay: 31 })
  })

  it('예산은 주식 수 단위일 때만 적립식 한도로 보낸다', () => {
    expect(buildDcaRequest({ ...values, unit: 'SHARES', budget: '5000000' }, 'AAPL', ctx)).toMatchObject({ sharesPerPurchase: 1, totalInvestmentLimit: 5000000 })
    const byAmount = buildDcaRequest({ ...values, budget: '5000000' }, 'AAPL', ctx)
    expect(byAmount).not.toHaveProperty('totalInvestmentLimit')
  })

  it('매달이면 개월 칸 값은 보지 않는다', () => {
    expect(buildDcaRequest({ ...values, months: '' }, 'AAPL', ctx)).toMatchObject({ investmentInterval: 1 })
  })
})
