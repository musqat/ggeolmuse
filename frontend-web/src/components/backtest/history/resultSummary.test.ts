import { describe, it, expect } from 'vitest'
import type { BacktestResult } from '../shared/backtestDisplay'
import { resultSummary } from './resultSummary'

describe('resultSummary', () => {
  it('한 전략 결과는 수익률 · 총자산 · 원화 연평균 · 낙폭', () => {
    const result = { mode: 'dca', totalReturnPercent: 12.5, totalAssetKrw: 1125000, metricsKrw: { cagr: 6, mdd: -9 } } as unknown as BacktestResult

    expect(resultSummary(result)).toEqual({ totalReturnPercent: 12.5, finalAssetKrw: 1125000, cagr: 6, mdd: -9 })
  })

  it('비교는 가장 좋은 항목이고 세부가 없으면 원화 평가 가치를 쓴다', () => {
    const best = { totalReturnPercent: 40, currentValueKrw: 1400000, additionalData: { totalAssetKrw: 1410000, metricsKrw: { cagr: 11, mdd: -20 } } }
    const compared = (bestPerformer: unknown) => ({ mode: 'compare-symbols', items: [], bestPerformer }) as unknown as BacktestResult

    expect(resultSummary(compared(best))).toEqual({ totalReturnPercent: 40, finalAssetKrw: 1410000, cagr: 11, mdd: -20 })
    expect(resultSummary(compared({ ...best, additionalData: null })).finalAssetKrw).toBe(1400000)
    expect(resultSummary(compared(null))).toEqual({})
  })

  it('가장 좋은 항목에 세부가 없으면 같은 이름의 비교 항목에서 읽는다', () => {
    const detail = { totalAssetKrw: 1410000, metricsKrw: { cagr: 11, mdd: -20 } }
    const best = { name: 'SPY', totalReturnPercent: 40, currentValueKrw: 1400000, additionalData: null }
    const items = [{ ...best, name: 'QQQ' }, { ...best, additionalData: detail }]
    const compared = { mode: 'compare-symbols', items, bestPerformer: best } as unknown as BacktestResult

    expect(resultSummary(compared)).toEqual({ totalReturnPercent: 40, finalAssetKrw: 1410000, cagr: 11, mdd: -20 })
  })
})
