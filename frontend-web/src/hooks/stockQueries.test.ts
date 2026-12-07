import { describe, it, expect, vi, beforeEach } from 'vitest'
import { stockApi } from '../services/api'
import { queryKeys, staleTimes } from '@services/queryKeys'
import { ohlcCandlesQuery, supportedSymbolsQuery } from './stockQueries'

vi.mock('../services/api', () => ({ stockApi: { getAllSymbols: vi.fn(), getOHLCData: vi.fn() } }))

const getAllSymbols = vi.mocked(stockApi.getAllSymbols)
const getOHLCData = vi.mocked(stockApi.getOHLCData)

// queryFn 을 컨텍스트 없이 부름(쓰지 않는 인자)
// eslint-disable-next-line @typescript-eslint/no-explicit-any
const run = (fn: unknown) => (fn as (ctx: any) => Promise<unknown>)({})

beforeEach(() => vi.clearAllMocks())

describe('supportedSymbolsQuery', () => {
  it('헤더 · 차트 · 거래 화면이 같은 키로 종목 코드를 대문자로 받는다', async () => {
    // eslint-disable-next-line @typescript-eslint/no-explicit-any
    getAllSymbols.mockResolvedValue({ data: [{ symbol: 'aapl' }, { symbol: 'MSFT' }] } as any)

    expect(supportedSymbolsQuery.queryKey).toEqual(['stock', 'symbols'])
    expect(supportedSymbolsQuery.staleTime).toBe(staleTimes.reference)
    expect(await run(supportedSymbolsQuery.queryFn)).toEqual(['AAPL', 'MSFT'])
  })

  it('배열이 아닌 응답은 빈 목록', async () => {
    // eslint-disable-next-line @typescript-eslint/no-explicit-any
    getAllSymbols.mockResolvedValue({ data: null } as any)

    expect(await run(supportedSymbolsQuery.queryFn)).toEqual([])
  })
})

describe('ohlcCandlesQuery', () => {
  it('차트 화면과 거래 화면이 같은 키(종목 · 시작일 · 종료일)로 받아 캔들로 바꾼다', async () => {
    // eslint-disable-next-line @typescript-eslint/no-explicit-any
    getOHLCData.mockResolvedValue({ data: [{ date: '2026-11-30', openPrice: 1, highPrice: 2, lowPrice: 1, closePrice: 1.5, volume: 3 }] } as any)

    const query = ohlcCandlesQuery('AAPL', '2026-11-01', '2026-11-30')

    expect(query.queryKey).toEqual(queryKeys.stock.ohlc('AAPL', { startDate: '2026-11-01', endDate: '2026-11-30' }))
    expect(query.staleTime).toBe(staleTimes.chart)
    const candles = (await run(query.queryFn)) as unknown[]
    expect(candles).toHaveLength(1)
    expect(getOHLCData).toHaveBeenCalledWith('AAPL', '2026-11-01', '2026-11-30')
  })
})
