import { describe, it, expect } from 'vitest'
import { buildMaBandRequest, type MaBandValues } from './request'

const ctx = { today: '2026-10-08' }

const values: MaBandValues = {
  startDate: '2023-01-01',
  endDate: '',
  investment: '1000000',
  bandWindow: '200',
  upperPercent: '2.5',
  lowerPercent: '2.5',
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

const BAND_ERROR = '밴드 기간은 2 ~ 250 사이 정수로, 위 · 아래 비율은 0 이상 100 미만으로 입력해주세요.'

describe('buildMaBandRequest', () => {
  it('다음 거래일 시가를 고르면 executionTiming 으로 싣고, 신호 난 날 종가면 싣지 않는다', () => {
    expect(buildMaBandRequest({ ...values, executionTiming: 'NEXT_DAY_OPEN' }, 'SPY', ctx)).toMatchObject({
      request: { executionTiming: 'NEXT_DAY_OPEN' },
    })
    expect(buildMaBandRequest({ ...values, executionTiming: 'SAME_DAY_CLOSE' }, 'SPY', ctx)).not.toHaveProperty('request.executionTiming')
  })

  it('양도세 · 연말 정리를 둘 다 켰을 때만 yearEndHarvest 를 싣는다', () => {
    expect(buildMaBandRequest({ ...values, capitalGainsTax: true, yearEndHarvest: true }, 'AAPL', ctx)).toMatchObject({
      request: { capitalGainsTax: true, yearEndHarvest: true },
    })
    expect(buildMaBandRequest({ ...values, capitalGainsTax: false, yearEndHarvest: true }, 'AAPL', ctx)).not.toHaveProperty('request.yearEndHarvest')
    expect(buildMaBandRequest({ ...values, capitalGainsTax: true, yearEndHarvest: false }, 'AAPL', ctx)).not.toHaveProperty('request.yearEndHarvest')
  })
  it('양도세를 켜고 현금이 모자랄 때 팔아 내기를 고르면 taxSale 로 싣고, 양도세를 끄면 싣지 않는다', () => {
    expect(buildMaBandRequest({ ...values, capitalGainsTax: true, taxSale: 'SELL' }, 'AAPL', ctx)).toMatchObject({
      request: { capitalGainsTax: true, taxSale: 'SELL' },
    })
    expect(buildMaBandRequest({ ...values, capitalGainsTax: false, taxSale: 'SELL' }, 'AAPL', ctx)).not.toHaveProperty('request.taxSale')
    expect(buildMaBandRequest({ ...values, capitalGainsTax: true }, 'AAPL', ctx)).not.toHaveProperty('request.taxSale')
  })

  it('원금 · 평균 기간을 숫자로, 위 · 아래 퍼센트를 소수 비율로 싣고 빈 종료일은 오늘로 보낸다', () => {
    expect(buildMaBandRequest(values, 'SPY', ctx)).toStrictEqual({
      request: {
        symbol: 'SPY',
        startDate: '2023-01-01',
        endDate: '2026-10-08',
        investmentAmount: 1000000,
        bandWindow: 200,
        upperRate: 0.025,
        lowerRate: 0.025,
        reinvestDividends: false,
        tradingFeeRate: 0,
        slippageRate: 0.001,
        dividendTaxRate: 0,
        capitalGainsTax: false,
        periodEnd: 'HOLD',
      },
    })
  })

  it('배당 재투자는 골라도 false 로, 기간 끝 매도 · 수동 환율은 고른 대로 싣는다', () => {
    expect(
      buildMaBandRequest({ ...values, reinvestDividends: true, periodEnd: 'SELL_AT_END', fxMode: 'manual' }, 'SPY', ctx)
    ).toMatchObject({
      request: { reinvestDividends: false, periodEnd: 'SELL_AT_END', purchaseFxRate: 1300, currentFxRate: 1350 },
    })
  })

  it('따로 고른 신호 종목은 signalSymbol 로 싣는다', () => {
    expect(buildMaBandRequest({ ...values, signalSymbol: '^NDX' }, 'QQQ', ctx)).toMatchObject({
      request: { symbol: 'QQQ', signalSymbol: '^NDX' },
    })
  })

  it('부분 익절 단계는 둔 때만 수익률 · 팔 퍼센트를 비율로 싣는다', () => {
    expect(buildMaBandRequest({ ...values, partialTakeProfits: [{ gain: '12.5', sell: '33.3' }] }, 'SPY', ctx)).toMatchObject({
      request: { partialTakeProfits: [{ gainRate: 0.125, sellRate: 0.333 }] },
    })
    const off = buildMaBandRequest({ ...values, partialTakeProfits: [] }, 'SPY', ctx)
    expect('request' in off && 'partialTakeProfits' in off.request).toBe(false)
  })

  it('트레일링 스탑은 적은 때만 하락 · 팔 퍼센트를 비율로 싣는다', () => {
    expect(buildMaBandRequest({ ...values, trailingStop: '12.5', trailingSell: '100' }, 'SPY', ctx)).toMatchObject({
      request: { trailingStopRate: 0.125, trailingSellRate: 1 },
    })
    const off = buildMaBandRequest(values, 'SPY', ctx)
    expect('request' in off && 'trailingStopRate' in off.request).toBe(false)
    expect('request' in off && 'trailingSellRate' in off.request).toBe(false)
  })

  it('평균 기간 2 · 250 과 비율 0 · 99.9 까지 보낸다', () => {
    expect(buildMaBandRequest({ ...values, bandWindow: '2', upperPercent: '0', lowerPercent: '99.9' }, 'SPY', ctx)).toMatchObject({
      request: { bandWindow: 2, upperRate: 0, lowerRate: 0.999 },
    })
    expect(buildMaBandRequest({ ...values, bandWindow: '250', upperPercent: '3.5' }, 'SPY', ctx)).toMatchObject({
      request: { bandWindow: 250, upperRate: 0.035 },
    })
  })

  it.each([
    [{ investment: '' }, '올바른 원금을 입력해주세요.'],
    [{ investment: '0' }, '올바른 원금을 입력해주세요.'],
    [{ bandWindow: '' }, BAND_ERROR],
    [{ bandWindow: '1' }, BAND_ERROR],
    [{ bandWindow: '251' }, BAND_ERROR],
    [{ bandWindow: '20.5' }, BAND_ERROR],
    [{ upperPercent: '' }, BAND_ERROR],
    [{ upperPercent: '100' }, BAND_ERROR],
    [{ lowerPercent: '' }, BAND_ERROR],
    [{ lowerPercent: '120' }, BAND_ERROR],
    [{ lowerPercent: '.' }, BAND_ERROR],
    [{ trailingStop: '0' }, '고점 대비 하락 비율은 0보다 크고 100보다 작아야 합니다.'],
    [{ trailingStop: '10', trailingSell: '101' }, '고점 대비 하락 때 팔 비율은 0보다 크고 100 이하여야 합니다.'],
    [{ partialTakeProfits: [{ gain: '20', sell: '0' }] }, '부분 익절 1단계 팔 비율은 0보다 크고 100 이하여야 합니다.'],
    [{ endDate: '2022-01-01' }, '시작일은 종료일보다 빠른 날짜여야 합니다.'],
    [{ endDate: '2023-01-01' }, '시작일은 종료일보다 빠른 날짜여야 합니다.'],
  ])('%o 는 막는다', (patch, error) => {
    expect(buildMaBandRequest({ ...values, ...patch }, 'SPY', ctx)).toEqual({ error })
  })
})
