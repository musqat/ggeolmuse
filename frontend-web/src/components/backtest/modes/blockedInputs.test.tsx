import { describe, it, expect, vi, beforeEach, afterEach } from 'vitest'
import type { ReactNode } from 'react'
import { act, renderHook } from '@testing-library/react'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import type { PeriodValues } from '../settings/period'
import { newRow, type PortfolioRow } from '../shared/portfolioRows'
import { PLAIN_OPTIONS } from '../testOptions'
import { useConditionalMode } from './conditional/useConditionalMode'
import { useDcaMode } from './dca/useDcaMode'
import { useMaBandMode } from './maBand/useMaBandMode'
import { useMaCrossMode } from './maCross/useMaCrossMode'
import { usePortfolioMode } from './portfolio/usePortfolioMode'
import { useSimpleMode } from './simple/useSimpleMode'
import { useStrategyComparisonMode } from './strategyComparison/useStrategyComparisonMode'
import { useSymbolComparisonMode } from './symbolComparison/useSymbolComparisonMode'
import type { SharedModeProps } from './types'

const TODAY = '2026-10-08'

const MODES = {
  simple: useSimpleMode,
  dca: useDcaMode,
  conditional: useConditionalMode,
  maCross: useMaCrossMode,
  maBand: useMaBandMode,
  portfolio: usePortfolioMode,
  symbols: useSymbolComparisonMode,
  strategies: useStrategyComparisonMode,
}
type ModeName = keyof typeof MODES

const PERIOD: PeriodValues = { start: '2023-01-02', end: '', agoCount: '1', agoUnit: 'YEAR', agoOn: false }

const sharedProps = (period: Partial<PeriodValues>): SharedModeProps => {
  const values = { ...PERIOD, ...period }
  const none = () => undefined
  return {
    symbol: 'AAPL',
    setSymbol: none,
    supportedSymbols: ['AAPL', 'MSFT'],
    period: { ...values, values, setStart: none, setEnd: none, setAgoCount: none, setAgoUnit: none, load: none },
    options: { values: PLAIN_OPTIONS, set: none, load: none },
    openManualFx: none,
    isAuthenticated: false,
  }
}

const wrapper = ({ children }: { children: ReactNode }) => (
  <QueryClientProvider client={new QueryClient()}>{children}</QueryClientProvider>
)

// 저장한 값을 부른 모드의 고칠 칸 수와 실행 준비 결과
const open = (name: ModeName, saved: object = {}, period: Partial<PeriodValues> = {}) => {
  const { result } = renderHook(() => MODES[name](sharedProps(period)), { wrapper })
  act(() => result.current.load(saved))
  return { errorCount: result.current.errorCount, prepared: result.current.prepare({ today: TODAY }) }
}

const row = (patch: Partial<PortfolioRow>) => ({ ...newRow('AAPL', '1000000', '100'), ...patch })
const chip = (type: string, params: object) => [
  { id: 's1', type: 'SIMPLE', name: '단순 매수', params: {} },
  { id: 's2', type, name: '둘째', params },
]

const BLOCKED: [ModeName, object][] = [
  ['simple', { amount: '' }],
  ['simple', { amount: '0' }],
  ['simple', { amount: '99999' }],
  ['simple', { unit: 'SHARES', shares: '1.5' }],
  ['dca', { amount: '0' }],
  ['dca', { unit: 'SHARES', shares: '1000001' }],
  ['dca', { unit: 'SHARES', budget: '0' }],
  ['dca', { cadence: 'MONTHS', months: '13' }],
  ['dca', { firstPick: { date: '2026-10-09', start: PERIOD.start } }],
  ['conditional', { amount: '' }],
  ['conditional', { unit: 'SHARES', shares: '0' }],
  ['conditional', { budget: '-1' }],
  ['conditional', { amount: '200000', budget: '100000' }],
  ['conditional', { maxPurchases: '1.5' }],
  ['conditional', { percent: '101' }],
  ['conditional', { takeProfit: '0' }],
  ['conditional', { stopLoss: '100' }],
  ['conditional', { trailingStop: '100' }],
  ['conditional', { trailingSell: '50' }],
  ['conditional', { partialTakeProfits: [{ gain: '20', sell: '50' }, { gain: '10', sell: '50' }] }],
  ['maCross', { amount: '0' }],
  ['maCross', { short: '60' }],
  ['maCross', { long: '251' }],
  ['maCross', { trailingStop: '10', trailingSell: '101' }],
  ['maCross', { partialTakeProfits: [{ gain: '20', sell: '0' }] }],
  ['maBand', { amount: '' }],
  ['maBand', { window: '1' }],
  ['maBand', { upper: '100' }],
  ['maBand', { lower: '' }],
  ['maBand', { trailingStop: '0' }],
  ['portfolio', { rows: [row({ symbol: '' })] }],
  ['portfolio', { rows: [row({}), row({ symbol: 'aapl' })] }],
  ['portfolio', { rows: [row({ amount: '1.5' })] }],
  ['portfolio', { rows: [row({ takeProfit: '0' })] }],
  ['portfolio', { rows: [row({ stopLoss: '100' })] }],
  ['portfolio', { rows: [row({ strategy: 'MA_CROSS', shortWindow: '90' })] }],
  ['portfolio', { rows: [row({ strategy: 'MA_BAND', upper: '100' })] }],
  ['portfolio', { allocation: 'WEIGHT', total: '0', rows: [row({})] }],
  ['portfolio', { allocation: 'WEIGHT', total: '1000000', rows: [row({ weight: '90' })] }],
  ['portfolio', { allocation: 'WEIGHT', total: '10', rows: [row({ weight: '99' }), row({ symbol: 'MSFT', weight: '1' })] }],
  ['portfolio', { method: 'DCA', cadence: 'MONTHS', months: '0', rows: [row({})] }],
  ['portfolio', { method: 'DCA', firstPick: { date: '2026-10-09', start: PERIOD.start }, rows: [row({})] }],
  ['symbols', { symbols: ['AAPL'] }],
  ['symbols', { symbols: ['AAPL', 'MSFT'], investment: '0' }],
  ['strategies', { chips: chip('SIMPLE', {}).slice(1) }],
  ['strategies', { investment: '' }],
  ['strategies', { chips: chip('DCA', { amountPerPurchase: '0' }) }],
  ['strategies', { chips: chip('CONDITIONAL_PURCHASE', { stopLoss: '100' }) }],
  ['strategies', { chips: chip('MA_CROSS', { shortWindow: '90' }) }],
  ['strategies', { chips: chip('MA_BAND', { bandWindow: '1' }) }],
]

const ALL = Object.keys(MODES) as ModeName[]
const GOOD: Partial<Record<ModeName, object>> = { symbols: { symbols: ['AAPL', 'MSFT'] } }

describe('요청이 막는 입력과 화면의 고칠 칸', () => {
  beforeEach(() => {
    vi.useFakeTimers({ toFake: ['Date'], now: new Date(`${TODAY}T12:00:00+09:00`) })
  })
  afterEach(() => {
    vi.useRealTimers()
  })

  it.each(ALL)('%s: 맞는 값이면 고칠 칸이 없고 실행을 준비한다', (name) => {
    const { errorCount, prepared } = open(name, GOOD[name])

    expect(errorCount).toBe(0)
    expect(prepared).toHaveProperty('params')
  })

  it.each(BLOCKED)('%s %o: 막는 값은 고칠 칸으로 센다', (name, saved) => {
    const { errorCount, prepared } = open(name, saved)

    expect(prepared).toBeNull()
    expect(errorCount).toBeGreaterThan(0)
  })

  it.each(ALL.flatMap((name) => [
    [name, { end: '2023-01-02' }],
    [name, { start: TODAY, end: '2026-10-09' }],
    [name, { start: '' }],
  ] as [ModeName, Partial<PeriodValues>][]))('%s 기간 %o: 고칠 칸으로 세고 실행을 준비하지 않는다', (name, period) => {
    const { errorCount, prepared } = open(name, GOOD[name], period)

    expect(errorCount).toBeGreaterThan(0)
    expect(prepared).toBeNull()
  })
})
