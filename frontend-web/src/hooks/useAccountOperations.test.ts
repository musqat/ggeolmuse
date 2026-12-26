import { describe, it, expect, vi, beforeEach, afterEach, type Mock } from 'vitest'
import { act, renderHook } from '@testing-library/react'
import { createElement, type ReactNode } from 'react'
import { QueryClient, QueryClientProvider, onlineManager } from '@tanstack/react-query'
import { accountsApi } from '../services/api'
import { notify } from '@/components/common/notify'
import { useAccountOperations } from './useAccountOperations'

vi.mock('../services/api', () => ({
  accountsApi: { createAccount: vi.fn(), depositKrw: vi.fn(), exchangeCurrency: vi.fn(), deleteAccount: vi.fn() },
}))

type Operations = ReturnType<typeof useAccountOperations>

let onSuccess: Mock<() => Promise<void>>
let client: QueryClient

const wrapper = ({ children }: { children: ReactNode }) => createElement(QueryClientProvider, { client }, children)

beforeEach(() => {
  vi.clearAllMocks()
  client = new QueryClient()
  onSuccess = vi.fn<() => Promise<void>>().mockResolvedValue(undefined)
  vi.spyOn(notify, 'success').mockImplementation(() => {})
  vi.spyOn(notify, 'error').mockImplementation(() => {})
})
afterEach(() => {
  onlineManager.setOnline(true)
  vi.restoreAllMocks()
})

describe('useAccountOperations', () => {
  it('입금 · 환전 · 삭제가 끝나면 계좌별 잔액과 거래 캐시를 비운다', async () => {
    vi.mocked(accountsApi.depositKrw).mockResolvedValue({} as never)
    const invalidate = vi.spyOn(client, 'invalidateQueries')
    const { result } = renderHook(() => useAccountOperations(onSuccess), { wrapper })

    await act(() => result.current.depositKrw({ accountId: 3, amount: 1000 }))

    expect(invalidate).toHaveBeenCalledWith({ queryKey: ['account', 'balance'] })
    expect(invalidate).toHaveBeenCalledWith({ queryKey: ['trade'] })
    // 환전은 통계(환율 탭)의 환전 기록도 바꿈
    expect(invalidate).toHaveBeenCalledWith({ queryKey: ['portfolio'] })
  })

  it('계좌를 지우면 받아 둔 거래 내역을 다시 받을 것으로 둔다', async () => {
    vi.mocked(accountsApi.deleteAccount).mockResolvedValue({} as never)
    client.setQueryData(['trade', 'history'], [{ accountId: 3 }])
    const { result } = renderHook(() => useAccountOperations(onSuccess), { wrapper })

    await act(() => result.current.deleteAccount({ accountId: 3 }))

    expect(client.getQueryState(['trade', 'history'])?.isInvalidated).toBe(true)
  })

  it('입금하면 알리고 다시 불러온다', async () => {
    vi.mocked(accountsApi.depositKrw).mockResolvedValue({} as never)
    const { result } = renderHook(() => useAccountOperations(onSuccess), { wrapper })

    await act(() => result.current.depositKrw({ accountId: 3, amount: 1000 }))

    expect(accountsApi.depositKrw).toHaveBeenCalledWith(3, { krwAmount: 1000 }, expect.any(String))
    expect(onSuccess).toHaveBeenCalledTimes(1)
    expect(notify.success).toHaveBeenCalledWith('입금이 완료되었습니다.')
  })

  it('연결이 끊긴 채 보내면 쌓아 두었다가 나중에 보내지 않고 바로 실패를 알린다', async () => {
    onlineManager.setOnline(false)
    vi.mocked(accountsApi.depositKrw).mockRejectedValue(new Error('down'))
    const { result } = renderHook(() => useAccountOperations(onSuccess), { wrapper })

    await expect(act(() => result.current.depositKrw({ accountId: 3, amount: 1000 }))).rejects.toThrow('down')

    expect(notify.error).toHaveBeenCalledWith('입금에 실패했습니다: down')
    expect(result.current.loading).toBe(false)
  })

  it('실패하면 실패 알림 뒤 그 오류가 그대로 난다', async () => {
    vi.mocked(accountsApi.depositKrw).mockRejectedValue(new Error('down'))
    const { result } = renderHook(() => useAccountOperations(onSuccess), { wrapper })

    await expect(act(() => result.current.depositKrw({ accountId: 3, amount: 1000 }))).rejects.toThrow('down')

    expect(notify.error).toHaveBeenCalledWith('입금에 실패했습니다: down')
    expect(onSuccess).not.toHaveBeenCalled()
  })

  // [이름, 부르기, API, 성공 알림, 실패 알림]
  const cases = [
    ['생성', (ops: Operations) => ops.createAccount({ accountName: '연습', commissionRate: 0.25, slippageRate: 0.1 }),
      'createAccount', '계좌가 생성되었습니다.', '계좌 생성에 실패했습니다: down'],
    ['환전', (ops: Operations) => ops.exchangeCurrency({ accountId: 3, fromCurrency: 'KRW', amount: 1000, exchangeRate: 1350 }),
      'exchangeCurrency', '환전이 완료되었습니다.', '환전에 실패했습니다: down'],
    ['삭제', (ops: Operations) => ops.deleteAccount({ accountId: 3 }),
      'deleteAccount', '계좌가 삭제되었습니다.', '계좌 삭제에 실패했습니다: down'],
  ] as const

  it.each(cases)('%s: 성공하면 다시 불러온 뒤 알린다', async (_name, call, method, successText) => {
    vi.mocked(accountsApi[method]).mockResolvedValue({} as never)
    const { result } = renderHook(() => useAccountOperations(onSuccess), { wrapper })

    await act(() => call(result.current))

    expect(onSuccess).toHaveBeenCalledTimes(1)
    expect(notify.success).toHaveBeenCalledWith(successText)
  })

  it.each(cases)('%s: 실패하면 실패 알림 뒤 그 오류가 그대로 난다', async (_name, call, method, _success, failureText) => {
    vi.mocked(accountsApi[method]).mockRejectedValue(new Error('down'))
    const { result } = renderHook(() => useAccountOperations(onSuccess), { wrapper })

    await expect(act(() => call(result.current))).rejects.toThrow('down')

    expect(notify.error).toHaveBeenCalledWith(failureText)
    expect(onSuccess).not.toHaveBeenCalled()
  })

  describe('중복 요청 키', () => {
    const keyOf = (mock: unknown, call: number) => vi.mocked(mock as Mock).mock.calls[call][2] as string

    it('실패한 입금을 같은 금액으로 다시 보내면 같은 키, 성공한 뒤에는 새 키를 싣는다', async () => {
      vi.mocked(accountsApi.depositKrw)
        .mockRejectedValueOnce(new Error('timeout'))
        .mockResolvedValue({} as never)
      const { result } = renderHook(() => useAccountOperations(onSuccess), { wrapper })

      await expect(act(() => result.current.depositKrw({ accountId: 3, amount: 1000 }))).rejects.toThrow('timeout')
      await act(() => result.current.depositKrw({ accountId: 3, amount: 1000 }))
      await act(() => result.current.depositKrw({ accountId: 3, amount: 1000 }))

      expect(keyOf(accountsApi.depositKrw, 0)).toEqual(expect.any(String))
      expect(keyOf(accountsApi.depositKrw, 1)).toBe(keyOf(accountsApi.depositKrw, 0))
      expect(keyOf(accountsApi.depositKrw, 2)).not.toBe(keyOf(accountsApi.depositKrw, 0))
    })

    it('금액이 바뀌거나 환전으로 바꾸면 새 키를 싣는다', async () => {
      vi.mocked(accountsApi.depositKrw).mockRejectedValue(new Error('down'))
      vi.mocked(accountsApi.exchangeCurrency).mockRejectedValue(new Error('down'))
      const { result } = renderHook(() => useAccountOperations(onSuccess), { wrapper })

      await expect(act(() => result.current.depositKrw({ accountId: 3, amount: 1000 }))).rejects.toThrow('down')
      await expect(act(() => result.current.depositKrw({ accountId: 3, amount: 2000 }))).rejects.toThrow('down')
      await expect(act(() => result.current.exchangeCurrency({
        accountId: 3, fromCurrency: 'KRW', amount: 2000, exchangeRate: 1350,
      }))).rejects.toThrow('down')

      const keys = [keyOf(accountsApi.depositKrw, 0), keyOf(accountsApi.depositKrw, 1), keyOf(accountsApi.exchangeCurrency, 0)]
      expect(new Set(keys).size).toBe(3)
    })
  })

  it('생성은 수수료 · 슬리피지를 소수로 보낸다', async () => {
    vi.mocked(accountsApi.createAccount).mockResolvedValue({} as never)
    const { result } = renderHook(() => useAccountOperations(onSuccess), { wrapper })

    await act(() => result.current.createAccount({ accountName: '연습', commissionRate: 0.25, slippageRate: 0.1 }))

    expect(accountsApi.createAccount).toHaveBeenCalledWith({ accountName: '연습', commissionRate: 0.0025, slippageRate: 0.001 })
  })
})
