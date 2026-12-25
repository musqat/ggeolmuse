import { describe, it, expect } from 'vitest'
import { act, renderHook } from '@testing-library/react'
import { DEFAULT_OPTIONS, fromOptionFields, taxSaleFields, toOptionFields, useBacktestOptions, yearEndFields, type BacktestOptions } from './backtestOptions'

describe('세부 설정 값', () => {
  it('기본값은 끝까지 보유 · 배당세 15% · 양도세 22%(현금이 생길 때 냄 · 연말 정리 끔) · 배당 현금 · 수수료 0.25% · 슬리피지 0.1% · 환율 자동이고 직접 입력 환율은 비움', () => {
    expect(DEFAULT_OPTIONS).toEqual({
      periodEnd: 'HOLD',
      reinvestDividends: false,
      tradingFeeRate: '0.25',
      slippageRate: '0.1',
      dividendTax: true,
      capitalGainsTax: true,
      taxSale: 'NONE',
      yearEndHarvest: false,
      fxMode: 'auto',
      manualPurchaseFxRate: '',
      manualCurrentFxRate: '',
    })
    expect(toOptionFields(DEFAULT_OPTIONS)).toStrictEqual({
      reinvestDividends: false,
      tradingFeeRate: 0.0025,
      slippageRate: 0.001,
      dividendTaxRate: 0.15,
      capitalGainsTax: true,
      periodEnd: 'HOLD',
    })
  })

  it('양도세를 끄면 false, 마지막 거래일에 팔기는 SELL_AT_END 로 보낸다', () => {
    expect(toOptionFields({ ...DEFAULT_OPTIONS, capitalGainsTax: false, periodEnd: 'SELL_AT_END' })).toMatchObject({
      capitalGainsTax: false,
      periodEnd: 'SELL_AT_END',
    })
  })

  it('수수료 · 슬리피지 칸을 비우면 0, 직접 입력 환율은 적은 쪽만 보내고 빈 쪽은 그 날짜 시장 환율', () => {
    expect(toOptionFields({ ...DEFAULT_OPTIONS, tradingFeeRate: '', slippageRate: '' })).toMatchObject({ tradingFeeRate: 0, slippageRate: 0 })
    expect(toOptionFields({ ...DEFAULT_OPTIONS, fxMode: 'manual', manualPurchaseFxRate: '1130' })).toStrictEqual({
      reinvestDividends: false,
      tradingFeeRate: 0.0025,
      slippageRate: 0.001,
      dividendTaxRate: 0.15,
      capitalGainsTax: true,
      periodEnd: 'HOLD',
      purchaseFxRate: 1130,
    })
    expect(toOptionFields({ ...DEFAULT_OPTIONS, fxMode: 'manual', manualCurrentFxRate: '1450' })).not.toHaveProperty('purchaseFxRate')
    expect(toOptionFields({ ...DEFAULT_OPTIONS, fxMode: 'auto', manualPurchaseFxRate: '1130' })).not.toHaveProperty('purchaseFxRate')
  })

  it('양도세 판매 설정은 양도세를 켜고 팔아 낼 때만 taxSale 로 싣고 다른 옵션 칸에는 넣지 않는다', () => {
    expect(taxSaleFields({ ...DEFAULT_OPTIONS, taxSale: 'SELL' })).toStrictEqual({ taxSale: 'SELL' })
    expect(taxSaleFields(DEFAULT_OPTIONS)).toStrictEqual({})
    expect(taxSaleFields({ ...DEFAULT_OPTIONS, taxSale: 'SELL', capitalGainsTax: false })).toStrictEqual({})
    const selling = { ...DEFAULT_OPTIONS, taxSale: 'SELL' as const }
    expect(toOptionFields(selling)).not.toHaveProperty('taxSale')
  })

  it('연말 정리는 양도세를 켜고 연말 정리를 켰을 때만 yearEndHarvest 로 싣고 다른 옵션 칸에는 넣지 않는다', () => {
    expect(yearEndFields({ ...DEFAULT_OPTIONS, yearEndHarvest: true })).toStrictEqual({ yearEndHarvest: true })
    expect(yearEndFields(DEFAULT_OPTIONS)).toStrictEqual({})
    expect(yearEndFields({ ...DEFAULT_OPTIONS, yearEndHarvest: true, capitalGainsTax: false })).toStrictEqual({})
    const harvesting = { ...DEFAULT_OPTIONS, yearEndHarvest: true }
    expect(toOptionFields(harvesting)).not.toHaveProperty('yearEndHarvest')
  })

  it('요청 칸으로 바꾼 값을 되돌리면 처음 값과 같다', () => {
    const changed: BacktestOptions = {
      periodEnd: 'SELL_AT_END',
      reinvestDividends: true,
      tradingFeeRate: '0.3',
      slippageRate: '0.2',
      dividendTax: false,
      capitalGainsTax: true,
      taxSale: 'SELL',
      yearEndHarvest: true,
      fxMode: 'manual',
      manualPurchaseFxRate: '1300',
      manualCurrentFxRate: '1400',
    }
    for (const options of [DEFAULT_OPTIONS, changed]) {
      expect(fromOptionFields({ ...toOptionFields(options), ...taxSaleFields(options), ...yearEndFields(options) })).toEqual(options)
    }
  })

  it('한 칸만 바꾸면 나머지 칸은 그대로다', () => {
    const { result } = renderHook(() => useBacktestOptions())

    act(() => result.current.set('slippageRate', '0.5'))
    act(() => result.current.set('fxMode', 'manual'))

    expect(result.current.values).toEqual({ ...DEFAULT_OPTIONS, slippageRate: '0.5', fxMode: 'manual' })
  })

  it('저장한 값을 넣으면 없거나 모양이 다른 칸은 기본값으로 둔다', () => {
    const { result } = renderHook(() => useBacktestOptions())

    act(() => result.current.load({ tradingFeeRate: '0.3', slippageRate: '0.2', dividendTax: false, fxMode: 'manual', reinvestDividends: 'yes' }))
    expect(result.current.values).toEqual({ ...DEFAULT_OPTIONS, tradingFeeRate: '0.3', slippageRate: '0.2', dividendTax: false, fxMode: 'manual' })
    act(() => result.current.load({ fxMode: 'other', periodEnd: 'SELL', capitalGainsTax: 'no' }))
    expect(result.current.values).toMatchObject({ fxMode: 'auto', periodEnd: 'HOLD', capitalGainsTax: true })
    act(() => result.current.load({ periodEnd: 'SELL_AT_END', capitalGainsTax: false, taxSale: 'SELL' }))
    expect(result.current.values).toEqual({ ...DEFAULT_OPTIONS, periodEnd: 'SELL_AT_END', capitalGainsTax: false, taxSale: 'SELL' })
    act(() => result.current.load({ taxSale: 'LOSS_FIRST' }))
    expect(result.current.values.taxSale).toBe('NONE')
  })
})
