import { describe, it, expect, vi, beforeEach } from 'vitest'
import { act, renderHook, waitFor } from '@testing-library/react'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { createElement, type ReactNode } from 'react'
import { stockApi } from '../services/api'
import { useTradingChart } from './useTradingChart'

vi.mock('../services/api', () => ({
  stockApi: { getOHLCData: vi.fn() },
}))

const bar = (date: string, close: number) => ({
  symbol: 'AAPL', date, openPrice: close, highPrice: close, lowPrice: close, closePrice: close, adjustedClose: close, volume: 1,
})
// 차트 기간 10-01 ~ 10-12 의 거래일(10-07 은 봉 없는 평일, 10-10 · 10-11 은 주말)
const CHART = [bar('2026-10-06', 100), bar('2026-10-08', 105), bar('2026-10-09', 108)]

const wrapper = ({ children }: { children: ReactNode }) =>
  createElement(QueryClientProvider, { client: new QueryClient({ defaultOptions: { queries: { retry: false } } }) }, children)

const renderChart = () =>
  renderHook(() => useTradingChart({ symbol: 'AAPL', timeframe: '직접설정', customStartDate: '2026-10-01', customEndDate: '2026-10-12' }), { wrapper })

beforeEach(() => {
  vi.clearAllMocks()
  vi.mocked(stockApi.getOHLCData).mockImplementation(async (symbol: string, start?: string, end?: string) => {
    if (symbol === 'MSFT') return { data: [] } as never
    if (start === '2026-06-01' && end === '2026-06-01') return { data: [bar('2026-06-01', 50)] } as never
    if (start === end) return { data: [] } as never
    return { data: CHART } as never
  })
})

describe('useTradingChart 거래일', () => {
  it('거래일을 고른 뒤 차트 기간만 바꾸면 고른 날과 그날 시세를 지키고, 종목을 바꾸면 최신 거래일로 간다', async () => {
    vi.mocked(stockApi.getOHLCData).mockImplementation(async (symbol: string, start?: string) => ({
      data: symbol === 'MSFT' ? [bar('2026-10-09', 300)] : CHART.filter(({ date }) => date >= (start ?? '')),
    }) as never)
    const { result, rerender } = renderHook(
      ({ symbol, start }) => useTradingChart({ symbol, timeframe: '직접설정', customStartDate: start, customEndDate: '2026-10-12' }),
      { wrapper, initialProps: { symbol: 'AAPL', start: '2026-10-01' } },
    )
    await waitFor(() => expect(result.current.tradeDate).toBe('2026-10-09'))
    await act(async () => { await result.current.selectTradeDate('2026-10-06') })

    rerender({ symbol: 'AAPL', start: '2026-10-08' })
    await waitFor(() => expect(result.current.chartData).toHaveLength(2))
    expect(result.current.tradeDate).toBe('2026-10-06')
    expect(result.current.selectedDateOHLC?.close).toBe(100)

    rerender({ symbol: 'MSFT', start: '2026-10-08' })
    await waitFor(() => expect(result.current.tradeDate).toBe('2026-10-09'))
    expect(result.current.selectedDateOHLC?.close).toBe(300)
  })

  it('가까운 앞 거래일은 차트 안에서 찾고, 차트 기간 앞이면 따로 받아 찾는다', async () => {
    const { result } = renderChart()
    await waitFor(() => expect(result.current.tradeDate).toBe('2026-10-09'))

    await act(async () => { await result.current.selectClosestTradeDate('2026-10-07') })
    expect(result.current.tradeDate).toBe('2026-10-06')

    vi.mocked(stockApi.getOHLCData).mockResolvedValueOnce({ data: [bar('2026-09-03', 90), bar('2026-09-04', 91)] } as never)
    await act(async () => { await result.current.selectClosestTradeDate('2026-09-06') })
    expect(result.current.tradeDate).toBe('2026-09-04')
    expect(result.current.selectedDateOHLC?.close).toBe(91)
    expect(result.current.tradeDateNotice).toBeNull()
  })

  it('일봉을 못 받으면 실패로 알리고 다시 받을 수 있다', async () => {
    vi.mocked(stockApi.getOHLCData).mockRejectedValueOnce(new Error('503'))
    const { result } = renderChart()
    await waitFor(() => expect(result.current.failed).toBe(true))

    act(() => { result.current.reload() })

    await waitFor(() => expect(result.current.chartData).toHaveLength(3))
    expect(result.current.failed).toBe(false)
  })

  it('일봉을 받는 중에 고른 거래일은 휴장일로 알리지 않고 그날 봉을 따로 받는다', async () => {
    let releaseChart!: () => void
    const chart = new Promise<void>((resolve) => { releaseChart = resolve })
    vi.mocked(stockApi.getOHLCData).mockImplementation(async (_symbol: string, start?: string, end?: string) => {
      if (start === end) return { data: CHART.filter(({ date }) => date === start) } as never
      await chart
      return { data: CHART } as never
    })
    const { result } = renderChart()

    await act(async () => { await result.current.selectTradeDate('2026-10-06') })
    expect(result.current.tradeDateNotice).toBeNull()
    expect(result.current.tradeDate).toBe('2026-10-06')

    releaseChart()
    await waitFor(() => expect(result.current.chartData).toHaveLength(3))
    expect(result.current.tradeDate).toBe('2026-10-06')
  })

  it('일봉을 못 받은 화면에서도 기간 안 거래일을 고를 수 있다', async () => {
    vi.mocked(stockApi.getOHLCData).mockRejectedValueOnce(new Error('503'))
    const { result } = renderChart()
    await waitFor(() => expect(result.current.failed).toBe(true))
    vi.mocked(stockApi.getOHLCData).mockResolvedValueOnce({ data: [bar('2026-10-08', 105)] } as never)

    await act(async () => { await result.current.selectTradeDate('2026-10-08') })

    expect(result.current.tradeDate).toBe('2026-10-08')
    expect(result.current.tradeDateNotice).toBeNull()
  })

  it('기간 밖 날짜의 시세를 못 받으면 날짜는 그대로 두고 안내를 띄운다', async () => {
    const { result } = renderChart()
    await waitFor(() => expect(result.current.tradeDate).toBe('2026-10-09'))
    vi.mocked(stockApi.getOHLCData).mockRejectedValueOnce(new Error('503'))

    await act(async () => { await result.current.selectTradeDate('2026-06-01') })

    expect(result.current.tradeDate).toBe('2026-10-09')
    expect(result.current.tradeDateNotice).toContain('불러오지 못했습니다')
  })

  it('날짜를 연달아 고르면 늦게 온 앞 응답이 나중 선택을 덮지 않는다', async () => {
    const { result } = renderChart()
    await waitFor(() => expect(result.current.tradeDate).toBe('2026-10-09'))
    let releaseSlow!: () => void
    const slow = new Promise<void>((resolve) => { releaseSlow = resolve })
    vi.mocked(stockApi.getOHLCData).mockImplementationOnce(async () => {
      await slow
      return { data: [bar('2026-05-01', 40)] } as never
    })

    let first!: Promise<void>
    act(() => { first = result.current.selectTradeDate('2026-05-01') })
    await act(async () => { await result.current.selectTradeDate('2026-06-01') })
    releaseSlow()
    await act(async () => { await first })

    expect(result.current.tradeDate).toBe('2026-06-01')
  })

  it('종목을 바꾸면 앞 종목에서 따로 받은 기간 밖 봉을 새 종목 시세로 쓰지 않는다', async () => {
    const { result, rerender } = renderHook(
      ({ symbol }) => useTradingChart({ symbol, timeframe: '직접설정', customStartDate: '2026-10-01', customEndDate: '2026-10-12' }),
      { wrapper, initialProps: { symbol: 'AAPL' } },
    )
    await waitFor(() => expect(result.current.tradeDate).toBe('2026-10-09'))
    await act(async () => { await result.current.selectTradeDate('2026-06-01') })
    expect(result.current.selectedDateOHLC?.close).toBe(50)

    rerender({ symbol: 'MSFT' })

    await waitFor(() => expect(stockApi.getOHLCData).toHaveBeenCalledWith('MSFT', '2026-10-01', '2026-10-12'))
    expect(result.current.selectedDateOHLC).toBeNull()
  })

  it('차트 기간 밖 날짜를 고르면 그날 봉을 따로 받아 그날 시세로 보인다', async () => {
    const { result } = renderChart()
    await waitFor(() => expect(result.current.tradeDate).toBe('2026-10-09'))

    await act(async () => { await result.current.selectTradeDate('2026-06-01') })

    expect(stockApi.getOHLCData).toHaveBeenCalledWith('AAPL', '2026-06-01', '2026-06-01')
    expect(result.current.tradeDate).toBe('2026-06-01')
    expect(result.current.selectedDateOHLC?.close).toBe(50)
    expect(result.current.tradeDateNotice).toBeNull()
  })

  it.each([
    ['주말', '2026-10-10'],
    ['차트 기간 안의 봉 없는 평일', '2026-10-07'],
    ['차트 기간 밖의 봉 없는 날', '2026-06-02'],
  ])('%s: 고르지 않고 휴장일이라고 알린다', async (_case, date) => {
    const { result } = renderChart()
    await waitFor(() => expect(result.current.tradeDate).toBe('2026-10-09'))

    await act(async () => { await result.current.selectTradeDate(date) })

    expect(result.current.tradeDate).toBe('2026-10-09')
    expect(result.current.selectedDateOHLC?.close).toBe(108)
    expect(result.current.tradeDateNotice).toBe(`${date} 은 시세가 없는 날(휴장일)이라 고를 수 없습니다`)
  })

  it('거래일을 다시 고르면 알림을 지운다', async () => {
    const { result } = renderChart()
    await waitFor(() => expect(result.current.tradeDate).toBe('2026-10-09'))
    await act(async () => { await result.current.selectTradeDate('2026-10-10') })

    await act(async () => { await result.current.selectTradeDate('2026-10-08') })

    expect(result.current.tradeDate).toBe('2026-10-08')
    expect(result.current.selectedDateOHLC?.close).toBe(105)
    expect(result.current.tradeDateNotice).toBeNull()
  })
})
