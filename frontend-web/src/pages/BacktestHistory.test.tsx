import { describe, it, expect, vi, beforeEach } from 'vitest'
import { render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { MemoryRouter } from 'react-router-dom'
import BacktestHistory from './BacktestHistory'
import { backtestApi } from '../services/api'
import { getLocalBacktestHistory } from '../utils/localBacktestHistory'

vi.mock('../services/api', () => ({
  backtestApi: { getHistory: vi.fn() },
}))

const auth = vi.hoisted(() => ({
  isAuthenticated: true,
  user: { email: 'tester@example.com' } as { email: string } | null,
}))
vi.mock('../hooks/useAuth', () => ({ useAuth: () => auth }))

vi.mock('../utils/localBacktestHistory', () => ({
  getLocalBacktestHistory: vi.fn(() => []),
}))

function renderPage() {
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } })
  const page = () => (
    <QueryClientProvider client={client}>
      <MemoryRouter>
        <BacktestHistory />
      </MemoryRouter>
    </QueryClientProvider>
  )
  const { rerender } = render(page())
  return () => rerender(page())
}

const record = (backtestId: string) => ({
  backtestId, userId: 'local' as const, backtestType: 'STRATEGY_SIMULATION' as const, fxRateMode: 'auto' as const,
  requestParams: JSON.stringify({ symbol: 'AAPL', startDate: '2023-01-01', endDate: '2026-10-23' }),
  createdAt: '2026-10-23T09:00:00',
})

beforeEach(() => {
  vi.clearAllMocks()
  auth.isAuthenticated = true
  auth.user = { email: 'tester@example.com' }
  vi.mocked(backtestApi.getHistory).mockResolvedValue({ data: { content: [], totalPages: 0 } } as never)
})

describe('지난 백테스트 기록 페이지', () => {
  it('로그인했으면 페이지 번호와 크기만 보내 이력을 조회하고 백테스트로 돌아가는 링크를 둔다', async () => {
    renderPage()

    expect(screen.getByRole('heading', { name: '지난 백테스트 기록' })).toBeInTheDocument()
    expect(screen.getByRole('link', { name: '← 백테스트' })).toHaveAttribute('href', '/backtest')
    await vi.waitFor(() => expect(backtestApi.getHistory).toHaveBeenCalledWith(0, 20))
    expect(await screen.findByText('백테스트를 실행하면 여기에 기록됩니다.')).toBeInTheDocument()
  })

  it('기록을 못 받으면 기록 없음 대신 실패와 다시 시도를 보이고, 누르면 다시 받는다', async () => {
    vi.mocked(backtestApi.getHistory).mockRejectedValueOnce(new Error('down'))
    renderPage()

    expect(await screen.findByRole('alert')).toHaveTextContent('백테스트 기록을 불러오지 못했습니다')
    expect(screen.queryByText('백테스트를 실행하면 여기에 기록됩니다.')).toBeNull()

    await userEvent.click(screen.getByRole('button', { name: '다시 시도' }))

    expect(await screen.findByText('백테스트를 실행하면 여기에 기록됩니다.')).toBeInTheDocument()
    expect(screen.queryByRole('alert')).toBeNull()
  })

  it('로그인하지 않았으면 서버에 묻지 않고 이 기기의 기록을 보인다', () => {
    auth.isAuthenticated = false
    auth.user = null
    renderPage()

    expect(getLocalBacktestHistory).toHaveBeenCalled()
    expect(backtestApi.getHistory).not.toHaveBeenCalled()
    expect(screen.getByText(/이 기기에 저장됩니다/)).toBeInTheDocument()
  })

  it('로그인했고 이 기기 기록이 있으면 계정 기록 아래에 따로 보인다', async () => {
    vi.mocked(getLocalBacktestHistory).mockReturnValue([record('3')])
    renderPage()

    const local = screen.getByRole('region', { name: '이 기기 기록' })
    expect(within(local).getByText('AAPL')).toBeInTheDocument()
    expect(within(local).getByText('로그인하지 않고 돌린 백테스트. 계정에는 없고 이 브라우저에만 남음')).toBeInTheDocument()
    expect(await screen.findByText('백테스트를 실행하면 여기에 기록됩니다.')).toBeInTheDocument()
  })

  it('이 기기 기록이 없으면 그 칸을 두지 않는다', async () => {
    vi.mocked(getLocalBacktestHistory).mockReturnValue([])
    renderPage()

    expect(await screen.findByText('백테스트를 실행하면 여기에 기록됩니다.')).toBeInTheDocument()
    expect(screen.queryByText('이 기기 기록')).toBeNull()
  })

  it('로그아웃하면 고른 기록과 비교를 비운다', async () => {
    const user = userEvent.setup()
    vi.mocked(backtestApi.getHistory).mockResolvedValue({ data: { content: [record('1'), record('2')], totalPages: 1 } } as never)
    vi.mocked(getLocalBacktestHistory).mockReturnValue([])
    const rerender = renderPage()
    for (const box of await screen.findAllByRole('checkbox')) await user.click(box)
    expect(screen.getByText('두 기록 비교')).toBeInTheDocument()

    vi.mocked(getLocalBacktestHistory).mockReturnValue([record('3')])
    auth.isAuthenticated = false
    auth.user = null
    rerender()

    expect(screen.queryByText('두 기록 비교')).not.toBeInTheDocument()
    expect(screen.getByRole('checkbox')).toBeEnabled()
  })
})
