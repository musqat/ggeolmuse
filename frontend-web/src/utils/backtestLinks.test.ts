import { describe, it, expect } from 'vitest'
import { chartBacktestSettings, holdingsBacktestSettings, holdingsPortfolioRequest, weightsSumTo100 } from './backtestLinks'

const holding = (symbol: string, currentValue: number, totalInvestedAmount = currentValue) =>
  ({ id: 1, accountId: 3, symbol, totalQuantity: 1, avgPurchasePrice: 1, totalInvestedAmount, createdAt: '', currentValue })

describe('weightsSumTo100', () => {
  it('금액 비율을 소수 둘째 자리로 내고, 반올림으로 남는 차이는 가장 큰 종목에 더해 합을 100 으로 맞춘다', () => {
    expect(weightsSumTo100([600, 300, 100])).toEqual([60, 30, 10])
    expect(weightsSumTo100([1, 1, 1])).toEqual([33.34, 33.33, 33.33])
    expect(weightsSumTo100([2, 1, 1, 1, 1, 1]).reduce((a, b) => a + b, 0)).toBeCloseTo(100, 10)
  })
})

describe('holdingsPortfolioRequest', () => {
  it('평가액 큰 순 10개를 비율 방식 줄로, 오늘까지 3년 기간 · 총 1천만 원 한 번에 사기로 만든다', () => {
    const holdings = Array.from({ length: 12 }, (_, i) => holding(`S${i + 1}`, 1200 - i * 100))

    const request = holdingsPortfolioRequest(holdings, '2026-12-14')

    expect(request).toMatchObject({
      startDate: '2023-12-14',
      endDate: '2026-12-14',
      allocation: 'WEIGHT',
      totalAmount: 10_000_000,
      method: 'LUMP_SUM',
    })
    expect(request?.assets.map((a) => a.symbol)).toEqual(['S1', 'S2', 'S3', 'S4', 'S5', 'S6', 'S7', 'S8', 'S9', 'S10'])
    expect(request?.assets.reduce((sum, a) => sum + (a.weightPercent ?? 0), 0)).toBeCloseTo(100, 10)
  })

  it('반올림해 0% 가 되는 종목은 뺀다', () => {
    const request = holdingsPortfolioRequest([holding('AAPL', 1_000_000), holding('TINY', 10)], '2026-12-14')

    expect(request?.assets).toEqual([{ symbol: 'AAPL', weightPercent: 100 }])
  })

  it('평가액이 없으면 투자 금액으로 재고, 보유가 없으면 만들지 않는다', () => {
    const request = holdingsPortfolioRequest([holding('AAPL', 0, 300), holding('MSFT', 100)], '2026-12-14')

    expect(request?.assets).toEqual([
      { symbol: 'AAPL', weightPercent: 75 },
      { symbol: 'MSFT', weightPercent: 25 },
    ])
    expect(holdingsPortfolioRequest([], '2026-12-14')).toBeNull()
  })
})

describe('chartBacktestSettings', () => {
  it('차트 종목을 오늘까지 1년 단순 매수 설정으로 만든다', () => {
    const settings = chartBacktestSettings('NVDA', '2026-12-14')

    expect(settings).toMatchObject({ mode: 'simple', symbol: 'NVDA', period: { start: '2025-12-14', end: '2026-12-14' } })
  })

  it('차트 · 보유 구성에서 넘어온 설정은 세부 설정을 비워 화면 기본값을 쓴다', () => {
    const request = holdingsPortfolioRequest([holding('AAPL', 100)], '2026-12-14')!

    expect(chartBacktestSettings('NVDA', '2026-12-14')?.options).toBeUndefined()
    expect(holdingsBacktestSettings(request)).toMatchObject({ mode: 'portfolio', options: undefined })
  })
})
