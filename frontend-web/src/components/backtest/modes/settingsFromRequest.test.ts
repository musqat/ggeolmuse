import { describe, it, expect } from 'vitest'
import { dayOfMonth, resolveFirstPurchase } from '../shared/dcaSchedule'
import { settingsFromRequest } from './settingsFromRequest'
import { DEFAULT_OPTIONS, type BacktestOptions } from '../shared/backtestOptions'
import { buildSimpleRequest } from './simple/request'
import { buildDcaRequest } from './dca/request'
import { buildConditionalRequest } from './conditional/request'
import { buildMaCrossRequest } from './maCross/request'
import { buildMaBandRequest } from './maBand/request'
import { buildPortfolioRequest } from './portfolio/request'
import { buildSymbolComparisonRequest } from './symbolComparison/request'
import { buildStrategyComparisonRequest } from './strategyComparison/request'
import { DEFAULTS as SIMPLE } from './simple/values'
import { DEFAULTS as DCA } from './dca/values'
import { DEFAULTS as CONDITIONAL } from './conditional/values'
import { DEFAULTS as MA_CROSS } from './maCross/values'
import { DEFAULTS as MA_BAND } from './maBand/values'
import { DEFAULTS as PORTFOLIO, readSaved as readPortfolio } from './portfolio/values'
import { DEFAULTS as SYMBOL_COMPARISON } from './symbolComparison/values'
import { DEFAULTS as STRATEGY_COMPARISON } from './strategyComparison/values'

// 화면 값 → 지금의 요청 만들기 → 기록 JSON → 되돌린 화면 값이 처음과 같은지
const ctx = { today: '2026-12-08' }
const START = '2024-01-02'
const END = '2024-06-28'

const options: BacktestOptions = {
  ...DEFAULT_OPTIONS,
  periodEnd: 'SELL_AT_END',
  tradingFeeRate: '0.3',
  slippageRate: '0.2',
  dividendTax: false,
  capitalGainsTax: true,
  fxMode: 'manual',
  manualPurchaseFxRate: '1300',
  manualCurrentFxRate: '1400',
}

const requestOf = (request: object | null): string => {
  if (!request) throw new Error('맞지 않는 칸이 있는 설정')
  return JSON.stringify(request)
}

const PERIOD = { start: START, end: END, agoCount: '1', agoUnit: 'YEAR', agoOn: false }

describe('settingsFromRequest', () => {
  it('단순 매수: 종목 · 기간 · 금액 · 세부 설정(수수료 · 슬리피지 · 환율 직접 입력)을 되돌린다', () => {
    const json = requestOf(buildSimpleRequest(
      { ...options, purchaseDate: START, saleDate: END, initialInvestment: '500000', unit: 'AMOUNT', shares: '1' }, 'AAPL', ctx))

    expect(settingsFromRequest('SIMPLE', json)).toMatchObject({
      mode: 'simple',
      symbol: 'AAPL',
      period: PERIOD,
      options: {
        periodEnd: 'SELL_AT_END', tradingFeeRate: '0.3', slippageRate: '0.2', dividendTax: false, capitalGainsTax: true,
        fxMode: 'manual', manualPurchaseFxRate: '1300', manualCurrentFxRate: '1400',
      },
      modes: { simple: { unit: 'AMOUNT', amount: '500000' } },
    })
  })

  it('슬리피지율이 없는 기록은 슬리피지 0 으로 되돌린다', () => {
    const settings = settingsFromRequest('SIMPLE', JSON.stringify({ symbol: 'AAPL', purchaseDate: START, saleDate: END }))

    expect(settings?.options).toMatchObject({ tradingFeeRate: '0', slippageRate: '0' })
  })

  it('양도세 칸이 없는 기록은 양도세를 끈 것으로 되돌린다', () => {
    const optionsOf = (capitalGainsTax?: boolean) =>
      settingsFromRequest('SIMPLE', JSON.stringify({ symbol: 'AAPL', purchaseDate: START, capitalGainsTax }))?.options

    expect(optionsOf()).toMatchObject({ capitalGainsTax: false })
    expect(optionsOf(true)).toMatchObject({ capitalGainsTax: true })
  })

  it('적립식: 주식 수 · 예산 · N개월마다 · 고른 첫 매수일을 되돌린다', () => {
    const json = requestOf(buildDcaRequest({
      ...DEFAULT_OPTIONS, startDate: START, endDate: END, amountPerPurchase: '100000', unit: 'SHARES', shares: '3',
      cadence: 'MONTHS', months: '2', firstPurchaseDate: '2024-01-15', firstPickedStart: START, budget: '5000000',
    }, 'MSFT', ctx))

    expect(settingsFromRequest('DCA', json)?.modes.dca).toEqual({
      unit: 'SHARES', shares: '3', budget: '5000000', cadence: 'MONTHS', months: '2',
      firstPick: { date: '2024-01-15', start: START },
    })
  })

  it('조건부 매수: 방향 · 비율 · 예산 · 횟수 · 익절 · 손절 · 트레일링 스탑 · 부분 익절을 되돌린다', () => {
    const json = requestOf(buildConditionalRequest({
      ...DEFAULT_OPTIONS, startDate: START, endDate: END, amountPerPurchase: '200000', unit: 'AMOUNT', shares: '1',
      totalInvestment: '2000000', maxPurchases: '5', direction: 'RISE', dropPercentage: '3',
      takeProfit: '20', stopLoss: '10', trailingStop: '7', trailingSell: '50',
      partialTakeProfits: [{ gain: '10', sell: '30' }, { gain: '25', sell: '50' }],
    }, 'NVDA', ctx))

    expect(settingsFromRequest('CONDITIONAL_PURCHASE', json)?.modes.conditional).toEqual({
      unit: 'AMOUNT', amount: '200000', budget: '2000000', maxPurchases: '5', direction: 'RISE', percent: '3',
      takeProfit: '20', stopLoss: '10', trailingStop: '7', trailingSell: '50',
      partialTakeProfits: [{ gain: '10', sell: '30' }, { gain: '25', sell: '50' }],
    })
  })

  it('이동평균 교차: 기간 둘 · 지수 신호 · 체결 시점을 되돌린다', () => {
    const json = requestOf(buildMaCrossRequest({
      ...DEFAULT_OPTIONS, startDate: START, endDate: END, investment: '3000000', shortWindow: '10', longWindow: '50',
      signalSymbol: '^GSPC', executionTiming: 'SAME_DAY_CLOSE',
    }, 'AAPL', ctx))

    expect(settingsFromRequest('MA_CROSS', json)?.modes['ma-cross']).toMatchObject({
      amount: '3000000', short: '10', long: '50', signal: '^GSPC', signalOther: '', executionTiming: 'SAME_DAY_CLOSE',
    })
  })

  it('이동평균 밴드: 평균 기간 · 위 · 아래 비율 · 직접 적은 신호 종목, 체결 시점이 없으면 신호 난 날 종가로 되돌린다', () => {
    const json = requestOf(buildMaBandRequest({
      ...DEFAULT_OPTIONS, startDate: START, endDate: END, investment: '1000000', bandWindow: '100', upperPercent: '3.5',
      lowerPercent: '2', signalSymbol: 'QQQ', executionTiming: 'NEXT_DAY_OPEN',
    }, 'AAPL', ctx)).replace(',"executionTiming":"NEXT_DAY_OPEN"', '')

    expect(settingsFromRequest('MA_BAND', json)?.modes['ma-band']).toMatchObject({
      amount: '1000000', window: '100', upper: '3.5', lower: '2', signal: 'other', signalOther: 'QQQ', executionTiming: 'SAME_DAY_CLOSE',
    })
  })

  it('포트폴리오: 비율 방식 줄마다 종목 · 비율 · 익절 · 줄 전략을 되돌린다', () => {
    const row = {
      amount: '', takeProfit: '', stopLoss: '', strategy: '' as const, shortWindow: '20', longWindow: '60',
      bandWindow: '200', upper: '2.5', lower: '2.5', executionTiming: 'NEXT_DAY_OPEN' as const, taxSaleOrder: 1,
    }
    const json = requestOf(buildPortfolioRequest({
      ...DEFAULT_OPTIONS, taxSale: 'NONE', startDate: START, endDate: END, allocation: 'WEIGHT', total: '10000000',
      method: 'LUMP_SUM', cadence: 'MONTHLY', months: '3', firstPurchaseDate: '', firstPickedStart: '', rebalance: 'NONE',
      rows: [
        { ...row, symbol: 'AAPL', weight: '60', takeProfit: '30' },
        { ...row, symbol: 'MSFT', weight: '40', strategy: 'MA_CROSS', shortWindow: '5', longWindow: '20', taxSaleOrder: 2 },
      ],
    }, ctx))

    const portfolio = settingsFromRequest('PORTFOLIO', json)?.modes.portfolio as { rows: object[]; allocation: string; total: string }
    expect(portfolio.allocation).toBe('WEIGHT')
    expect(portfolio.total).toBe('10000000')
    expect(portfolio.rows).toMatchObject([
      { symbol: 'AAPL', weight: '60', takeProfit: '30', strategy: '' },
      { symbol: 'MSFT', weight: '40', strategy: 'MA_CROSS', shortWindow: '5', longWindow: '20' },
    ])
  })

  it('포트폴리오: 체결 시점이 없는 이동평균 줄은 신호 난 날 종가로, 전략 없는 줄은 비워 되돌린다', () => {
    const json = JSON.stringify({
      assets: [{ symbol: 'AAPL', strategy: { type: 'MA_CROSS', shortWindow: 5, longWindow: 20 } }, { symbol: 'MSFT' }, { symbol: 'SPY', strategy: { type: 'DCA' } }],
    })

    const portfolio = settingsFromRequest('PORTFOLIO', json)?.modes.portfolio as { rows: { executionTiming?: string }[] }
    expect(portfolio.rows.map((row) => row.executionTiming)).toEqual(['SAME_DAY_CLOSE', undefined, undefined])
  })

  it('포트폴리오: 이동평균 · 밴드 값이 없는 줄은 그 칸을 기본값으로 연다', () => {
    const json = JSON.stringify({ assets: [{ symbol: 'MSFT', amount: 100000, weightPercent: 100 }] })

    const { rows } = readPortfolio(settingsFromRequest('PORTFOLIO', json)?.modes.portfolio)
    expect(rows).toMatchObject([{ symbol: 'MSFT', shortWindow: '20', longWindow: '60', bandWindow: '200', upper: '2.5', lower: '2.5' }])
  })

  it('종목 비교: 종목 목록과 금액을 되돌린다', () => {
    const json = requestOf(buildSymbolComparisonRequest(
      { ...DEFAULT_OPTIONS, symbols: ['AAPL', 'MSFT', 'NVDA'], purchaseDate: START, saleDate: END, investment: '2000000' }, ctx))

    const settings = settingsFromRequest('SYMBOL_COMPARISON', json)
    expect(settings?.period).toEqual(PERIOD)
    expect(settings?.modes['compare-symbols']).toEqual({ symbols: ['AAPL', 'MSFT', 'NVDA'], investment: '2000000' })
  })

  it('전략 비교: 칩마다 종류 · 화면 이름 · 칸을 되돌린다', () => {
    const json = requestOf(buildStrategyComparisonRequest({
      ...DEFAULT_OPTIONS, symbol: 'AAPL', startDate: START, endDate: END, investment: '5000000',
      chips: [
        { id: 'c1', type: 'SIMPLE', name: '단순 매수', params: {} },
        { id: 'c2', type: 'MA_CROSS', name: '이동평균 교차 2', params: { shortWindow: '5', longWindow: '30' } },
      ],
    }, ctx))

    expect(settingsFromRequest('STRATEGY_COMPARISON', json)?.modes['compare-strategies']).toMatchObject({
      investment: '5000000',
      chips: [
        { type: 'SIMPLE', name: '단순 매수' },
        { type: 'MA_CROSS', name: '이동평균 교차 2', params: { shortWindow: '5', longWindow: '30' } },
      ],
    })
  })

  it.each([
    ['2024-02-05', '2024-02-29'],
    ['2024-02-29', '2024-02-29'],
    ['2024-04-02', '2024-04-30'],
  ])('매달 31일에 사는 적립식(시작일 %s)은 첫 매수일이 말일로 옮겨졌어도 투자일 31일을 지킨다', (startDate, firstPurchaseDate) => {
    const request = { symbol: 'AAPL', startDate, endDate: END, amountPerPurchase: 100000, frequency: 'MONTHLY', investmentInterval: 1, purchaseDay: 31, firstPurchaseDate }
    const { firstPick } = settingsFromRequest('DCA', JSON.stringify(request))?.modes.dca as { firstPick: { date: string; start: string } }

    expect(dayOfMonth(firstPick.date)).toBe(31)
    expect(resolveFirstPurchase(startDate, 'MONTHLY', firstPick)).toBe(firstPurchaseDate)
  })

  it('전략 비교: 시작일에 처음 사는 매주 적립식 칩은 첫 매수일을 고르지 않은 것으로 되돌린다', () => {
    const chipOf = (firstPurchaseDate: string) => {
      const json = JSON.stringify({
        symbol: 'AAPL', startDate: START, endDate: END, investmentAmount: 1000000,
        strategies: [{ strategyType: 'DCA', name: '적립식', amountPerPurchase: 100000, frequency: 'WEEKLY', firstPurchaseDate }],
      })
      const { chips } = settingsFromRequest('STRATEGY_COMPARISON', json)?.modes['compare-strategies'] as { chips: { params: object }[] }
      return chips[0].params
    }

    expect(chipOf(START)).not.toHaveProperty('firstPurchaseDate')
    expect(chipOf('2024-01-10')).toMatchObject({ firstPurchaseDate: '2024-01-10', firstPickedStart: START })
  })

  it.each([
    ['SIMPLE', SIMPLE],
    ['DCA', DCA],
    ['CONDITIONAL_PURCHASE', CONDITIONAL],
    ['MA_CROSS', MA_CROSS],
    ['MA_BAND', MA_BAND],
    ['PORTFOLIO', PORTFOLIO],
    ['SYMBOL_COMPARISON', SYMBOL_COMPARISON],
    ['STRATEGY_COMPARISON', STRATEGY_COMPARISON],
  ] as const)('%s: 되돌린 칸 이름은 모두 화면 기본값에 있는 칸이다', (historyMode, defaults) => {
    const [restored] = Object.values(settingsFromRequest(historyMode, '{}')?.modes ?? {})

    expect(Object.keys(restored as object)).not.toHaveLength(0)
    expect(Object.keys(defaults)).toEqual(expect.arrayContaining(Object.keys(restored as object)))
  })

  it('JSON 이 아니면 null', () => {
    expect(settingsFromRequest('SIMPLE', '{')).toBeNull()
    expect(settingsFromRequest('SIMPLE', '[]')).toBeNull()
  })
})
