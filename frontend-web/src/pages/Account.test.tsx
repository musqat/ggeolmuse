import { describe, it, expect, vi, beforeEach, afterEach } from 'vitest'
import { render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { MemoryRouter } from 'react-router-dom'
import { accountsApi, portfolioApi } from '../services/api'
import { useAuth } from '../hooks/useAuth'
import { notify } from '@/components/common/notify'
import Account from './Account'

vi.mock('../services/api', () => ({
  accountsApi: {
    getAccounts: vi.fn(), getCurrentExchangeRate: vi.fn(), getAccountBalance: vi.fn(), getExchangeRateRange: vi.fn(),
    depositKrw: vi.fn(), createAccount: vi.fn(), exchangeCurrency: vi.fn(), deleteAccount: vi.fn(),
  },
  portfolioApi: { getPortfolio: vi.fn(), getPortfolioSummary: vi.fn() },
}))
vi.mock('../hooks/useAuth', () => ({ useAuth: vi.fn() }))

const ACCOUNT = { accountId: 3, accountName: '연습', commissionRate: 0.0025, usdBalance: 100, krwBalance: 1_000_000 }

function renderPage() {
  vi.mocked(useAuth).mockReturnValue({ isAuthenticated: true } as never)
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } })
  render(
    <QueryClientProvider client={client}>
      <MemoryRouter>
        <Account />
      </MemoryRouter>
    </QueryClientProvider>
  )
}

beforeEach(() => {
  vi.clearAllMocks()
  vi.spyOn(notify, 'success').mockImplementation(() => {})
  vi.spyOn(notify, 'error').mockImplementation(() => {})
  vi.mocked(accountsApi.getAccounts).mockResolvedValue({ data: [ACCOUNT] } as never)
  vi.mocked(accountsApi.getCurrentExchangeRate).mockResolvedValue({ data: 1350 } as never)
  vi.mocked(accountsApi.getAccountBalance).mockResolvedValue({
    data: { balanceKrw: 1_000_000, balanceUsd: 100, slippageRate: 0.001, currentExchangeRate: 1350 },
  } as never)
  vi.mocked(portfolioApi.getPortfolio).mockResolvedValue({ data: [] } as never)
})
afterEach(() => vi.restoreAllMocks())

describe('Account', () => {
  it('불러오는 동안 화면 읽기용 상태 표시를 보인다', async () => {
    renderPage()

    expect(screen.getByRole('status', { name: '불러오는 중' })).toBeInTheDocument()
    expect(await screen.findByText('₩1,000,000')).toBeInTheDocument()
    expect(screen.queryByRole('status')).toBeNull()
  })

  it('계좌 카드마다 잔액을 보이고 숨기기를 누르면 가린다', async () => {
    const user = userEvent.setup()
    renderPage()

    expect(await screen.findByText('₩1,000,000')).toBeInTheDocument()
    expect(screen.getByText('$100.00')).toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: '잔액 숨기기' }))

    expect(screen.queryByText('₩1,000,000')).toBeNull()
    expect(screen.getAllByText('₩***,***').length).toBeGreaterThan(0)
    expect(screen.getByText('$***.**')).toBeInTheDocument()
  })

  it('머리의 통계 단추는 계좌 통계 화면으로 간다', async () => {
    renderPage()

    expect(await screen.findByRole('link', { name: '통계' })).toHaveAttribute('href', '/account/stats')
  })

  it('환율을 못 받아도 계좌 카드와 입금을 쓸 수 있고, 다시 시도하면 총 자산을 보인다', async () => {
    const user = userEvent.setup()
    vi.spyOn(console, 'warn').mockImplementation(() => {})
    vi.mocked(accountsApi.getAccountBalance).mockRejectedValueOnce(new Error('503'))
    renderPage()

    expect(await screen.findByText('₩1,000,000')).toBeInTheDocument()
    expect(screen.getByText('입금')).toBeInTheDocument()
    expect(screen.getByRole('alert')).toHaveTextContent('환율을 불러오지 못해 총 자산을 계산하지 못했습니다')

    await user.click(screen.getByRole('button', { name: '다시 시도' }))

    expect(await screen.findByText('₩1,135,000')).toBeInTheDocument()
    expect(screen.queryByRole('alert')).toBeNull()
  })

  it('계좌 목록을 못 받으면 총 자산 ₩0 대신 오류를 보이고, 다시 시도하면 계좌를 보인다', async () => {
    const user = userEvent.setup()
    vi.mocked(accountsApi.getAccounts).mockRejectedValueOnce(new Error('503'))
    renderPage()

    await screen.findByRole('alert')
    expect(screen.queryByText('총 자산')).toBeNull()

    await user.click(screen.getByRole('button', { name: '다시 시도' }))

    expect(await screen.findByText('연습')).toBeInTheDocument()
  })

  it('계좌가 없으면 만들기 안내를 보인다', async () => {
    vi.mocked(accountsApi.getAccounts).mockResolvedValue({ data: [] } as never)
    renderPage()

    expect(await screen.findByText('계좌가 없습니다')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: '계좌 생성하기' })).toBeInTheDocument()
  })

  it('카드의 입금은 그 계좌로 입금 창을 열고 보낸다', async () => {
    const user = userEvent.setup()
    vi.mocked(accountsApi.depositKrw).mockResolvedValue({} as never)
    renderPage()

    await user.click(await screen.findByRole('button', { name: '입금' }))
    await user.type(screen.getByPlaceholderText('입금할 금액을 입력하세요'), '100000')
    await user.click(screen.getByRole('button', { name: '입금하기' }))

    expect(accountsApi.depositKrw).toHaveBeenCalledWith(3, { krwAmount: 100000 }, expect.any(String))
    expect(notify.success).toHaveBeenCalledWith('입금이 완료되었습니다.')
  })

  it('카드의 환전은 그 계좌로 환전 창을 열고 보낸다', async () => {
    const user = userEvent.setup()
    vi.mocked(accountsApi.exchangeCurrency).mockResolvedValue({} as never)
    vi.mocked(accountsApi.getExchangeRateRange).mockResolvedValue({ data: { min: 1000, max: 2000 } } as never)
    renderPage()

    await user.click(await screen.findByRole('button', { name: '환전' }))
    await user.type(screen.getByPlaceholderText('환전할 KRW 금액'), '135000')
    await user.click(screen.getByRole('button', { name: '환전하기' }))

    await waitFor(() => expect(notify.success).toHaveBeenCalledWith('환전이 완료되었습니다.'))
    expect(accountsApi.exchangeCurrency).toHaveBeenCalledWith(3, {
      fromCurrency: 'KRW', toCurrency: 'USD', originalAmount: 135000, exchangeRate: 1350,
    }, expect.any(String))
  })

  it('카드의 삭제는 확인 창을 거쳐 그 계좌를 지운다', async () => {
    const user = userEvent.setup()
    vi.mocked(accountsApi.deleteAccount).mockResolvedValue({} as never)
    renderPage()

    await user.click(await screen.findByRole('button', { name: '삭제' }))
    await user.click(screen.getByRole('button', { name: '삭제하기' }))

    await waitFor(() => expect(notify.success).toHaveBeenCalledWith('계좌가 삭제되었습니다.'))
    expect(accountsApi.deleteAccount).toHaveBeenCalledWith(3)
  })
})
