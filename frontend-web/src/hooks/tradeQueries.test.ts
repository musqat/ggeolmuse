import { describe, it, expect, vi } from 'vitest'
import { tradeApi } from '../services/api'
import { staleTimes } from '@services/queryKeys'
import { tradeHistoryQuery } from './tradeQueries'

vi.mock('../services/api', () => ({ tradeApi: { history: vi.fn() } }))

describe('tradeHistoryQuery', () => {
  it('거래 내역 화면과 거래 화면 탭이 같은 키로 받고 빈 응답은 빈 목록', async () => {
    // eslint-disable-next-line @typescript-eslint/no-explicit-any
    vi.mocked(tradeApi.history).mockResolvedValue({ data: null } as any)

    expect(tradeHistoryQuery.queryKey).toEqual(['trade', 'history'])
    expect(tradeHistoryQuery.staleTime).toBe(staleTimes.recent)
    // eslint-disable-next-line @typescript-eslint/no-explicit-any
    expect(await (tradeHistoryQuery.queryFn as (ctx: any) => Promise<unknown>)({})).toEqual([])
  })
})
