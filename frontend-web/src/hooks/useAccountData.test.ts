import { describe, it, expect, vi, beforeEach } from 'vitest'
import { act, renderHook, waitFor } from '@testing-library/react'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { createElement, type ReactNode } from 'react'
import { accountsApi, portfolioApi } from '../services/api'
import { useAccountData } from './useAccountData'
import { useAccounts } from './useAccounts'

vi.mock('../services/api', () => ({
  accountsApi: { getAccounts: vi.fn(), getCurrentExchangeRate: vi.fn(), getAccountBalance: vi.fn() },
  portfolioApi: { getPortfolio: vi.fn(), getPortfolioSummary: vi.fn() },
}))

// 테스트마다 새 클라이언트로 감쌈
const wrapper = ({ children }: { children: ReactNode }) =>
  createElement(QueryClientProvider, { client: new QueryClient({ defaultOptions: { queries: { retry: false } } }) }, children)

const ACCOUNTS = [
  { accountId: 1, krwBalance: 1_000_000, usdBalance: 100 },
  { accountId: 2, krwBalance: 500_000, usdBalance: 0 },
]

beforeEach(() => {
  vi.clearAllMocks()
  vi.mocked(accountsApi.getAccounts).mockResolvedValue({ data: ACCOUNTS } as never)
  vi.mocked(accountsApi.getCurrentExchangeRate).mockResolvedValue({ data: 1350 } as never)
  vi.mocked(accountsApi.getAccountBalance).mockResolvedValue({ data: { currentExchangeRate: 1350 } } as never)
  vi.mocked(portfolioApi.getPortfolio).mockResolvedValue({ data: [{ symbol: 'AAPL', currentPrice: 200 }] } as never)
  vi.mocked(portfolioApi.getPortfolioSummary).mockResolvedValue({ data: { totalCurrentValue: 200, holdings: [{ accountId: 1, currentValue: 200 }] } } as never)
})

describe('useAccountData 총자산', () => {
  it('계좌가 많아도 잔액은 목록에서 읽고 환율을 받을 요청 하나만 더 보낸다', async () => {
    const many = Array.from({ length: 30 }, (_, i) => ({ accountId: i + 1, krwBalance: 1_000, usdBalance: 0 }))
    vi.mocked(accountsApi.getAccounts).mockResolvedValue({ data: many } as never)

    const { result } = renderHook(() => useAccountData(true), { wrapper })

    await waitFor(() => expect(result.current.cashKrw).toBe(30_000))
    expect(accountsApi.getAccountBalance).toHaveBeenCalledTimes(1)
  })

  it('서버가 대체 환율로 답했는지 알린다', async () => {
    vi.mocked(accountsApi.getAccountBalance).mockResolvedValue({ data: { currentExchangeRate: 1350, exchangeRateFallback: true } } as never)

    const { result } = renderHook(() => useAccountData(true), { wrapper })

    await waitFor(() => expect(result.current.exchangeRateFallback).toBe(true))
  })

  it('계좌마다 원화와 달러 × 환율을 더한 현금에 주식 평가액 × 환율을 더한다', async () => {
    const { result } = renderHook(() => useAccountData(true), { wrapper })

    // 1,000,000 + 100 × 1,350 + 500,000 + 200 × 1,350
    await waitFor(() => expect(result.current.totalAssets).toBe(1_905_000))
  })

  it('현금은 계좌마다 원화와 달러 × 환율을 더한다', async () => {
    const { result } = renderHook(() => useAccountData(true), { wrapper })

    // 1,000,000 + 100 × 1,350 + 500,000
    await waitFor(() => expect(result.current.cashKrw).toBe(1_635_000))
  })

  it('환율은 따로 받지 않고 잔액 응답의 현재 환율로 세어, 현재 환율 API 가 안 돼도 보인다', async () => {
    vi.mocked(accountsApi.getCurrentExchangeRate).mockRejectedValue(new Error('503'))

    const { result } = renderHook(() => useAccountData(true), { wrapper })

    await waitFor(() => expect(result.current.totalAssets).toBe(1_905_000))
    expect(result.current.currentExchangeRate).toBe(1350)
    expect(accountsApi.getCurrentExchangeRate).not.toHaveBeenCalled()
  })

  it('주식 평가액은 보유 현재가를 되돌려 보내지 않고 서버가 계산한 요약 하나로 받는다', async () => {
    const { result } = renderHook(() => useAccountData(true), { wrapper })

    await waitFor(() => expect(result.current.totalAssets).toBe(1_905_000))
    expect(result.current.stocksUnavailable).toBe(false)
    expect(portfolioApi.getPortfolio).not.toHaveBeenCalled()
    expect(portfolioApi.getPortfolioSummary).toHaveBeenCalledTimes(1)
    expect(portfolioApi.getPortfolioSummary).toHaveBeenCalledWith()
  })

  it('계좌 하나의 총자산은 그 계좌 원화 + 달러 × 환율에 그 계좌 보유 평가액 × 환율을 더한다', async () => {
    vi.mocked(portfolioApi.getPortfolioSummary).mockResolvedValue({
      data: { totalCurrentValue: 200, holdings: [{ accountId: 1, currentValue: 150 }, { accountId: 2, currentValue: 50 }] },
    } as never)

    const { result } = renderHook(() => useAccountData(true), { wrapper })

    // 1,000,000 + 100 × 1,350 + 150 × 1,350
    await waitFor(() => expect(result.current.assetsOf(1)).toBe(1_337_500))
    // 500,000 + 50 × 1,350
    expect(result.current.assetsOf(2)).toBe(567_500)
    expect(result.current.assetsOf(9)).toBe(0)
  })

  it('목록에 없는(방금 지운) 계좌의 보유는 총자산에 넣지 않는다', async () => {
    vi.mocked(portfolioApi.getPortfolioSummary).mockResolvedValue({
      data: { totalCurrentValue: 500, holdings: [{ accountId: 1, currentValue: 200 }, { accountId: 9, currentValue: 300 }] },
    } as never)

    const { result } = renderHook(() => useAccountData(true), { wrapper })

    await waitFor(() => expect(result.current.totalAssets).toBe(1_905_000))
  })

  it('환율을 못 받아도 계좌는 보이고 원화 합계를 못 낸다고 알린다', async () => {
    vi.spyOn(console, 'warn').mockImplementation(() => {})
    vi.mocked(accountsApi.getAccountBalance).mockRejectedValue(new Error('503'))

    const { result } = renderHook(() => useAccountData(true), { wrapper })

    await waitFor(() => expect(result.current.accounts).toHaveLength(2))
    expect(result.current.rateUnavailable).toBe(true)
  })

  it('포트폴리오 요약을 못 받으면 현금만 더한다', async () => {
    vi.spyOn(console, 'warn').mockImplementation(() => {})
    vi.mocked(portfolioApi.getPortfolioSummary).mockRejectedValue(new Error('down'))

    const { result } = renderHook(() => useAccountData(true), { wrapper })

    await waitFor(() => expect(result.current.totalAssets).toBe(1_635_000))
    expect(result.current.stocksUnavailable).toBe(true)
  })

  it('현재가가 없어 총자산에서 빠진 종목을 계좌마다 알린다', async () => {
    vi.mocked(portfolioApi.getPortfolioSummary).mockResolvedValue({
      data: {
        totalCurrentValue: 200,
        holdings: [
          { accountId: 1, symbol: 'AAPL', currentValue: 200 },
          { accountId: 1, symbol: 'XYZ', currentValue: null },
          { accountId: 2, symbol: 'XYZ' },
          { accountId: 2, symbol: 'ABC' },
          { accountId: 9, symbol: 'OLD' },
        ],
      },
    } as never)

    const { result } = renderHook(() => useAccountData(true), { wrapper })

    await waitFor(() => expect(result.current.unpricedOf('all')).toEqual(['XYZ', 'ABC']))
    expect(result.current.unpricedOf(1)).toEqual(['XYZ'])
  })

  it('로그인 전이면 계좌를 묻지 않고 총자산은 0 이다', () => {
    const { result } = renderHook(() => useAccountData(false), { wrapper })

    expect(accountsApi.getAccounts).not.toHaveBeenCalled()
    expect(result.current.totalAssets).toBe(0)
  })
})

// 앱과 같은 신선 기간(5분)
const appClient = () => new QueryClient({ defaultOptions: { queries: { retry: false, staleTime: 5 * 60 * 1000 } } })
const withClient = (client: QueryClient) => ({ children }: { children: ReactNode }) =>
  createElement(QueryClientProvider, { client }, children)
const useHeaderFirst = () => { const data = useAccountData(true); const list = useAccounts(true); return { data, list } }
const useScreenFirst = () => { const list = useAccounts(true); const data = useAccountData(true); return { data, list } }

describe('useAccountData 계좌 목록', () => {
  it.each([['헤더', useHeaderFirst], ['화면', useScreenFirst]])('%s 쪽이 먼저 불러도 계좌 목록은 한 번만 부른다', async (_, hooks) => {
    const { result } = renderHook(hooks, { wrapper: withClient(appClient()) })

    await waitFor(() => expect(result.current.data.accounts).toHaveLength(2))
    expect(result.current.list.accounts).toHaveLength(2)
    expect(accountsApi.getAccounts).toHaveBeenCalledTimes(1)
  })

  it('다시 불러오면 계좌 목록도 새로 받는다', async () => {
    const { result } = renderHook(() => useAccountData(true), { wrapper: withClient(appClient()) })
    await waitFor(() => expect(result.current.accounts).toHaveLength(2))
    vi.mocked(accountsApi.getAccounts).mockResolvedValue({ data: [{ accountId: 1 }, { accountId: 2 }, { accountId: 3 }] } as never)

    await act(() => result.current.refetch())

    await waitFor(() => expect(result.current.accounts).toHaveLength(3))
  })

  it('거래 뒤 계좌 쿼리 둘을 같이 무효화해도 계좌 목록은 한 번만 다시 부른다', async () => {
    const client = appClient()
    const { result } = renderHook(useHeaderFirst, { wrapper: withClient(client) })
    await waitFor(() => expect(result.current.data.accounts).toHaveLength(2))
    vi.mocked(accountsApi.getAccounts).mockClear()

    await act(() => Promise.all([
      client.invalidateQueries({ queryKey: ['account'] }),
      client.invalidateQueries({ queryKey: ['accounts'] }, { cancelRefetch: false }),
    ]))

    expect(accountsApi.getAccounts).toHaveBeenCalledTimes(1)
  })
})
