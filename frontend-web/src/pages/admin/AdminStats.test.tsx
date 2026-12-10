import { describe, it, expect, vi, beforeEach } from 'vitest'
import { render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { backtestAdminApi, chatAdminApi, tradeAdminApi } from '@services/adminApi'
import AdminStats from './AdminStats'

vi.mock('@services/adminApi', () => ({
  backtestAdminApi: { getStats: vi.fn() },
  chatAdminApi: { getStats: vi.fn() },
  tradeAdminApi: { getStats: vi.fn() },
}))

const BACKTEST = {
  days: 90, runs: 144,
  symbols: [{ key: 'AAPL', count: 41 }, { key: 'TSLA', count: 33 }],
  modes: [{ key: 'DCA', count: 62 }, { key: 'NEW_MODE', count: 1 }],
  modeSymbols: [{ mode: 'DCA', symbol: 'AAPL', count: 18 }],
}
const CHAT = {
  days: 90, conversations: 71, recommendations: 31, beyond_requests: 22,
  symbols: [{ key: 'NVDA', label: 'NVDA', count: 23 }],
  modes: [{ key: 'DCA', label: '정해진 주기로 나눠 사기(적립식)', count: 14 }],
  beyond: [{ key: 'INDICATOR', label: '보조지표 조건(RSI 등)', count: 8 }],
}
const TRADE = { days: 90, trades: 312, symbols: [{ key: 'AAPL', count: 88 }] }

beforeEach(() => {
  vi.clearAllMocks()
  vi.mocked(backtestAdminApi.getStats).mockResolvedValue(BACKTEST)
  vi.mocked(chatAdminApi.getStats).mockResolvedValue(CHAT)
  vi.mocked(tradeAdminApi.getStats).mockResolvedValue(TRADE)
})

const rowsOf = (title: string) =>
  within(screen.getByRole('region', { name: title })).getAllByRole('listitem').map((item) => item.textContent)

describe('AdminStats', () => {
  it('요약 숫자 다섯은 탭과 상관없이 보이고 백테스트 탭이 먼저 열린다', async () => {
    render(<AdminStats />)

    expect(await screen.findByText('144')).toBeInTheDocument()
    expect(screen.getByRole('group', { name: '요약' }).textContent).toBe(
      '백테스트 실행144종목 대화71전략 추천31없는 전략 요청22모의 거래312')
    expect(rowsOf('많이 돌린 종목')).toEqual(['1AAPL41', '2TSLA33'])
    expect(rowsOf('많이 돌린 종류')).toEqual(['1적립식62', '2NEW_MODE1'])
    expect(rowsOf('종류별 많이 돌린 종목')).toEqual(['1적립식 · AAPL18'])
    expect(backtestAdminApi.getStats).toHaveBeenCalledWith(90)
  })

  it('AI 대화 · 거래 탭은 그 영역 순위를 보인다', async () => {
    render(<AdminStats />)
    await screen.findByText('144')

    await userEvent.click(screen.getByRole('tab', { name: 'AI 대화' }))
    expect(rowsOf('물어본 종목')).toEqual(['1NVDA23'])
    expect(rowsOf('물어본 전략 (있는 것)')).toEqual(['1정해진 주기로 나눠 사기(적립식)14'])
    expect(rowsOf('원하는데 없는 전략')).toEqual(['1보조지표 조건(RSI 등)8'])

    await userEvent.click(screen.getByRole('tab', { name: '거래' }))
    expect(rowsOf('많이 거래한 종목')).toEqual(['1AAPL88'])
  })

  it('기간을 바꾸면 셋을 그 기간으로 다시 부른다', async () => {
    render(<AdminStats />)
    await screen.findByText('144')

    await userEvent.click(screen.getByRole('button', { name: '7일' }))

    expect(backtestAdminApi.getStats).toHaveBeenLastCalledWith(7)
    expect(chatAdminApi.getStats).toHaveBeenLastCalledWith(7)
    expect(tradeAdminApi.getStats).toHaveBeenLastCalledWith(7)
    expect(screen.getByRole('button', { name: '7일' })).toHaveAttribute('aria-pressed', 'true')
  })

  it('한 서비스를 못 불러오면 그 숫자는 - 이고 그 탭만 문구를 보인다', async () => {
    vi.mocked(chatAdminApi.getStats).mockRejectedValue(new Error('down'))
    render(<AdminStats />)
    await screen.findByText('144')

    const summary = screen.getByRole('group', { name: '요약' })
    expect(within(summary).getByText('종목 대화').nextSibling?.textContent).toBe('-')
    expect(within(summary).getByText('모의 거래').nextSibling?.textContent).toBe('312')
    await userEvent.click(screen.getByRole('tab', { name: 'AI 대화' }))
    expect(screen.getByText('AI 대화 통계를 불러오지 못했습니다.')).toBeInTheDocument()
  })

  it('순위가 비면 없다고 보인다', async () => {
    vi.mocked(tradeAdminApi.getStats).mockResolvedValue({ days: 90, trades: 0, symbols: [] })
    render(<AdminStats />)
    await screen.findByText('144')

    await userEvent.click(screen.getByRole('tab', { name: '거래' }))
    expect(within(screen.getByRole('region', { name: '많이 거래한 종목' })).getByText('기록이 없습니다')).toBeInTheDocument()
  })
})
