import { describe, it, expect } from 'vitest'
import { buildMaCrossRequest, type MaCrossValues } from './request'
import { PLAIN_OPTIONS } from '../../testOptions'

const ctx = { today: '2026-10-08' }

const values: MaCrossValues = {
  ...PLAIN_OPTIONS,
  startDate: '2023-01-01',
  endDate: '',
  investment: '1000000',
  shortWindow: '20',
  longWindow: '60',
  executionTiming: 'NEXT_DAY_OPEN',
}

describe('buildMaCrossRequest', () => {
  it('고른 체결 시점을 늘 executionTiming 으로 싣는다', () => {
    expect(buildMaCrossRequest({ ...values, executionTiming: 'NEXT_DAY_OPEN' }, 'SPY', ctx)).toMatchObject({ executionTiming: 'NEXT_DAY_OPEN' })
    expect(buildMaCrossRequest({ ...values, executionTiming: 'SAME_DAY_CLOSE' }, 'SPY', ctx)).toMatchObject({ executionTiming: 'SAME_DAY_CLOSE' })
  })

  it('양도세 · 연말 정리를 둘 다 켰을 때만 yearEndHarvest 를 싣는다', () => {
    expect(buildMaCrossRequest({ ...values, capitalGainsTax: true, yearEndHarvest: true }, 'AAPL', ctx)).toMatchObject({ capitalGainsTax: true, yearEndHarvest: true })
    expect(buildMaCrossRequest({ ...values, capitalGainsTax: false, yearEndHarvest: true }, 'AAPL', ctx)).not.toHaveProperty('yearEndHarvest')
    expect(buildMaCrossRequest({ ...values, capitalGainsTax: true, yearEndHarvest: false }, 'AAPL', ctx)).not.toHaveProperty('yearEndHarvest')
  })
  it('양도세를 켜고 현금이 모자랄 때 팔아 내기를 고르면 taxSale 로 싣고, 양도세를 끄면 싣지 않는다', () => {
    expect(buildMaCrossRequest({ ...values, capitalGainsTax: true, taxSale: 'SELL' }, 'AAPL', ctx)).toMatchObject({ capitalGainsTax: true, taxSale: 'SELL' })
    expect(buildMaCrossRequest({ ...values, capitalGainsTax: false, taxSale: 'SELL' }, 'AAPL', ctx)).not.toHaveProperty('taxSale')
    expect(buildMaCrossRequest({ ...values, capitalGainsTax: true }, 'AAPL', ctx)).not.toHaveProperty('taxSale')
  })

  it('원금 · 두 기간을 숫자로 싣고 빈 종료일은 오늘로 보낸다', () => {
    expect(buildMaCrossRequest(values, 'AAPL', ctx)).toStrictEqual({
      symbol: 'AAPL',
      startDate: '2023-01-01',
      endDate: '2026-10-08',
      investmentAmount: 1000000,
      shortWindow: 20,
      longWindow: 60,
      reinvestDividends: false,
      tradingFeeRate: 0,
      slippageRate: 0.001,
      dividendTaxRate: 0,
      capitalGainsTax: false,
      periodEnd: 'HOLD',
      executionTiming: 'NEXT_DAY_OPEN',
    })
  })

  it('배당 재투자는 골라도 false 로, 기간 끝 매도 · 수동 환율은 고른 대로 싣는다', () => {
    expect(
      buildMaCrossRequest({ ...values, reinvestDividends: true, periodEnd: 'SELL_AT_END', fxMode: 'manual' }, 'AAPL', ctx)
    ).toMatchObject({ reinvestDividends: false, periodEnd: 'SELL_AT_END', purchaseFxRate: 1300, currentFxRate: 1350 })
  })

  it('따로 고른 신호 종목은 signalSymbol 로 싣는다', () => {
    expect(buildMaCrossRequest({ ...values, signalSymbol: '^GSPC' }, 'SPY', ctx)).toMatchObject({ symbol: 'SPY', signalSymbol: '^GSPC' })
  })

  it('부분 익절 단계는 둔 때만 수익률 · 팔 퍼센트를 비율로 싣는다', () => {
    expect(buildMaCrossRequest({ ...values, partialTakeProfits: [{ gain: '12.5', sell: '33.3' }] }, 'SPY', ctx)).toMatchObject({ partialTakeProfits: [{ gainRate: 0.125, sellRate: 0.333 }] })
    const off = buildMaCrossRequest({ ...values, partialTakeProfits: [] }, 'SPY', ctx)
    expect(off).not.toHaveProperty('partialTakeProfits')
  })

  it('트레일링 스탑은 적은 때만 하락 · 팔 퍼센트를 비율로 싣는다', () => {
    expect(buildMaCrossRequest({ ...values, trailingStop: '12.5', trailingSell: '100' }, 'SPY', ctx)).toMatchObject({ trailingStopRate: 0.125, trailingSellRate: 1 })
    const off = buildMaCrossRequest(values, 'SPY', ctx)
    expect(off).not.toHaveProperty('trailingStopRate')
    expect(off).not.toHaveProperty('trailingSellRate')
  })

  it('짧은 기간 2 · 긴 기간 250 까지 보낸다', () => {
    expect(buildMaCrossRequest({ ...values, shortWindow: '2', longWindow: '250' }, 'AAPL', ctx)).toMatchObject({ shortWindow: 2, longWindow: 250 })
  })

  it.each([
    [{ investment: '' }],
    [{ investment: '0' }],
    [{ shortWindow: '' }],
    [{ shortWindow: '1' }],
    [{ longWindow: '251' }],
    [{ shortWindow: '20.5' }],
    [{ shortWindow: '60' }],
    [{ shortWindow: '90' }],
    [{ trailingStop: '0' }],
    [{ trailingStop: '10', trailingSell: '101' }],
    [{ partialTakeProfits: [{ gain: '20', sell: '0' }] }],
    [{ endDate: '2022-01-01' }],
    [{ endDate: '2023-01-01' }],
  ])('%o 는 막는다', (patch) => {
    expect(buildMaCrossRequest({ ...values, ...patch }, 'AAPL', ctx)).toBeNull()
  })
})
