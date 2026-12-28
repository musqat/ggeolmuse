import { beforeEach, describe, it, expect, vi } from 'vitest'
import { act, renderHook } from '@testing-library/react'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import type React from 'react'
import { useBacktestRunner } from './useBacktestRunner'
import { saveLocalBacktestHistory } from '@utils/localBacktestHistory'
import { tokenManager } from '@utils/auth'
import type { PreparedRun, RunInputs } from './types'

vi.mock('@utils/localBacktestHistory', () => ({ saveLocalBacktestHistory: vi.fn() }))

const prepared = (execute: PreparedRun['execute']) =>
  ({ execute, historyType: 'STRATEGY_SIMULATION', params: {}, fxMode: 'auto', mode: 'dca', failureMessage: '실패' }) as unknown as PreparedRun

const inputs = {} as RunInputs

const setup = (isAuthenticated: boolean) => {
  const client = new QueryClient()
  const invalidate = vi.spyOn(client, 'invalidateQueries')
  const wrapper = ({ children }: { children: React.ReactNode }) => (
    <QueryClientProvider client={client}>{children}</QueryClientProvider>
  )
  const { result } = renderHook(() => useBacktestRunner(isAuthenticated), { wrapper })
  return { result, invalidate }
}

const token = vi.spyOn(tokenManager, 'getToken')

beforeEach(() => {
  vi.mocked(saveLocalBacktestHistory).mockClear()
  token.mockReturnValue('token')
})

describe('useBacktestRunner 기록', () => {
  it('로그인해서 실행이 끝나면 서버가 남긴 기록 목록을 다시 받는다', async () => {
    const { result, invalidate } = setup(true)

    await act(() => result.current.run(prepared(async () => ({}) as never), inputs))

    expect(invalidate).toHaveBeenCalledWith({ queryKey: ['backtest', 'history'] })
  })

  it('실행하는 사이 로그인이 끝났으면 이 기기에 기록을 남긴다', async () => {
    const { result, invalidate } = setup(true)
    token.mockReturnValue(null)

    await act(() => result.current.run(prepared(async () => ({ mode: 'dca', totalReturnPercent: 12.5 }) as never), inputs))

    expect(saveLocalBacktestHistory).toHaveBeenCalledTimes(1)
    expect(saveLocalBacktestHistory).toHaveBeenCalledWith('STRATEGY_SIMULATION', {}, 'auto', 'DCA', expect.objectContaining({ totalReturnPercent: 12.5 }))
    expect(invalidate).not.toHaveBeenCalled()
  })

  it('실행이 실패하거나 로그인하지 않았으면 서버 기록 목록은 그대로 둔다', async () => {
    const failed = setup(true)
    await act(() => failed.result.current.run(prepared(async () => { throw new Error('down') }), inputs))
    const guest = setup(false)
    await act(() => guest.result.current.run(prepared(async () => ({}) as never), inputs))

    expect(failed.invalidate).not.toHaveBeenCalled()
    expect(guest.invalidate).not.toHaveBeenCalled()
  })
})
