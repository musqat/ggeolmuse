import { describe, it, expect, vi, beforeEach, afterEach } from 'vitest'
import { act, render, screen, waitFor, fireEvent, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter } from 'react-router-dom'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { AxiosError, type AxiosResponse } from 'axios'
import { stockApi, tradeApi } from '../services/api'
import { useAuth } from '../hooks/useAuth'
import { useAccounts } from '@/hooks/useAccounts'
import Trading from './Trading'
import { notify } from '@/components/common/notify'

vi.mock('../services/api', () => ({
  stockApi: { getAllSymbols: vi.fn(), getOHLCData: vi.fn() },
  tradeApi: { buy: vi.fn(), sell: vi.fn(), getTrade: vi.fn() },
}))
vi.mock('../hooks/useAuth', () => ({ useAuth: vi.fn() }))
vi.mock('@/hooks/useAccounts', () => ({ useAccounts: vi.fn() }))
// 주문 흐름만(캔버스 차트 · 거래내역 탭 · 매수 가능 패널은 따로 테스트)
vi.mock('../components/trading/TradingChartSection', () => ({ default: () => null }))
vi.mock('../components/trading/TradeHistoryTab', () => ({ default: () => <div>거래내역 탭</div> }))
vi.mock('../components/trading/TradingCapacityPanel', () => ({ default: () => null }))

const OHLC = [
  { symbol: 'AAPL', date: '2026-10-08', openPrice: 100, highPrice: 110, lowPrice: 95, closePrice: 105, adjustedClose: 105, volume: 1 },
  { symbol: 'AAPL', date: '2026-10-09', openPrice: 106, highPrice: 112, lowPrice: 101, closePrice: 108, adjustedClose: 108, volume: 1 },
]
const TRADE = { id: 41, tradeType: 'BUY', symbol: 'AAPL', quantity: 10, price: 108, fee: 1.08, totalAmount: 1081.08, tradeDate: '2026-10-09' }
const httpError = (detail: string, errorCode?: string) =>
  new AxiosError('fail', 'ERR', undefined, undefined, { status: 400, data: { detail, errorCode }, statusText: '', headers: {}, config: {} } as AxiosResponse)

let alertSpy: ReturnType<typeof vi.spyOn>
let errorSpy: ReturnType<typeof vi.spyOn>

function renderPage({ accounts = [{ accountId: 3, accountName: '연습' }], path = '/trading', accountsState = {} } = {}) {
  vi.mocked(useAuth).mockReturnValue({ isAuthenticated: true } as never)
  vi.mocked(useAccounts).mockReturnValue({
    accounts, selectedAccountId: accounts[0]?.accountId ?? null, setSelectedAccountId: vi.fn(), ...accountsState,
  } as never)
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } })
  const invalidate = vi.spyOn(client, 'invalidateQueries')
  render(
    <QueryClientProvider client={client}>
      <MemoryRouter initialEntries={[path]}>
        <Trading />
      </MemoryRouter>
    </QueryClientProvider>
  )
  return { invalidate }
}

// 차트 응답을 받아 거래일이 마지막 거래일로 잡힐 때까지
const waitForChart = () => waitFor(() => expect(screen.getAllByText(/2026-10-09/).length).toBeGreaterThan(0))
const submitButton = () => screen.getAllByRole('button', { name: /^(매수|매도)$/ }).at(-1)!
// 주문 유형(시가 · 종가 · 지정가) 드롭다운을 지정가로 바꾸고 가격 입력
const setLimitPrice = async (price: string) => {
  const priceType = screen.getAllByRole('combobox').find((el) => (el as HTMLSelectElement).value === 'close')!
  fireEvent.change(priceType, { target: { value: 'limit' } })
  fireEvent.change(await screen.findByPlaceholderText('0.00'), { target: { value: price } })
}

let confirmSpy: ReturnType<typeof vi.spyOn>

beforeEach(() => {
  vi.clearAllMocks()
  vi.mocked(stockApi.getAllSymbols).mockResolvedValue({ data: [{ symbol: 'aapl' }, { symbol: 'msft' }] } as never)
  vi.mocked(stockApi.getOHLCData).mockResolvedValue({ data: OHLC } as never)
  alertSpy = vi.spyOn(notify, 'success').mockImplementation(() => {})
  errorSpy = vi.spyOn(notify, 'error').mockImplementation(() => {})
  confirmSpy = vi.spyOn(notify, 'confirm').mockResolvedValue(true)
})
afterEach(() => vi.restoreAllMocks())

describe('Trading 주소의 종목', () => {
  it('주소에 symbol 이 있으면 그 종목(대문자)으로 시작한다', async () => {
    renderPage({ path: '/trading?symbol=msft' })

    await waitFor(() => expect(stockApi.getOHLCData).toHaveBeenCalled())
    expect(vi.mocked(stockApi.getOHLCData).mock.calls[0][0]).toBe('MSFT')
  })
})

describe('Trading 주문', () => {
  it('종가 매수: 마지막 거래일 · 종가로 주문하고 체결 문구를 띄운 뒤 수량을 1 로 되돌린다', async () => {
    vi.mocked(tradeApi.buy).mockResolvedValue({ data: TRADE } as never)
    const { invalidate } = renderPage()
    await waitForChart()

    await userEvent.click(submitButton())

    await waitFor(() => expect(tradeApi.buy).toHaveBeenCalledWith({
      accountId: 3, symbol: 'AAPL', quantity: 10, tradeDate: '2026-10-09', priceType: 'CLOSE', manualPrice: undefined,
    }, expect.any(String)))
    expect(alertSpy).toHaveBeenCalledWith(expect.stringContaining('매수 주문이 체결되었습니다.'))
    // 잔고 · 보유가 바뀌어 거래 · 포트폴리오 · 계좌 쪽 조회를 다시 받음
    expect(invalidate).toHaveBeenCalledWith({ queryKey: ['trade'] })
    expect(invalidate).toHaveBeenCalledWith({ queryKey: ['portfolio'] })
    expect(invalidate).toHaveBeenCalledWith({ queryKey: ['account'] })
    expect(invalidate).toHaveBeenCalledWith({ queryKey: ['accounts'] }, { cancelRefetch: false })
    expect(screen.getByLabelText('수량')).toHaveValue('1')
  })

  it('주문 전에 종목 · 수량 · 거래일 · 기준가 · 예상 금액을 확인받고, 취소하면 보내지 않는다', async () => {
    confirmSpy.mockResolvedValueOnce(false)
    renderPage()
    await waitForChart()

    await userEvent.click(submitButton())

    await waitFor(() => expect(confirmSpy).toHaveBeenCalledOnce())
    const [message] = confirmSpy.mock.calls[0] as [string]
    expect(message).toContain('AAPL 10주 매수')
    expect(message).toContain('2026-10-09')
    expect(message).toMatch(/기준가 \$/)
    expect(message).toMatch(/예상 금액 \$.*\(슬리피지 · 수수료 별도\)/)
    expect(tradeApi.buy).not.toHaveBeenCalled()
  })

  it('매수는 빨강 · 매도는 파랑으로 토글과 주문 버튼 색이 거래 내역 표시와 같다', async () => {
    renderPage()
    await waitForChart()

    expect(submitButton().className).toContain('bg-red-600')
    expect(screen.getAllByRole('button', { name: '매수' })[0]).toHaveAttribute('aria-pressed', 'true')
    expect(screen.getAllByRole('button', { name: '매도' })[0]).toHaveAttribute('aria-pressed', 'false')
    await userEvent.click(screen.getAllByRole('button', { name: '매도' })[0])
    expect(screen.getAllByRole('button', { name: '매도' }).every((b) => !b.className.includes('bg-green'))).toBe(true)
    expect(screen.getAllByRole('button', { name: '매도' }).some((b) => b.className.includes('bg-blue-600'))).toBe(true)
  })

  it('주문 요청이 끝나기 전에는 매수 버튼을 다시 눌러도 한 번만 보내고 버튼을 막는다', async () => {
    let finish!: (value: unknown) => void
    vi.mocked(tradeApi.buy).mockImplementation(() => new Promise((resolve) => { finish = resolve }) as never)
    renderPage()
    await waitForChart()

    await userEvent.dblClick(submitButton())

    expect(tradeApi.buy).toHaveBeenCalledTimes(1)
    expect(submitButton()).toBeDisabled()
    await act(async () => finish({ data: TRADE }))
    await waitFor(() => expect(submitButton()).toBeEnabled())
  })

  it('시세가 없는 종목으로 바꾸면 이전 종목 가격으로 주문 금액을 셈하지 않는다', async () => {
    const user = userEvent.setup()
    vi.mocked(stockApi.getOHLCData).mockImplementation(async (symbol: string) => ({ data: symbol === 'AAPL' ? OHLC : [] }) as never)
    renderPage()
    await waitForChart()
    // 종가 108 × 10주
    expect(screen.getByText('$1,080.00')).toBeInTheDocument()

    const search = screen.getByPlaceholderText('종목명 또는 티커 입력')
    await user.clear(search)
    await user.type(search, 'MSFT')
    await user.click(screen.getAllByTestId('symbol-option').find((option) => option.textContent?.startsWith('MSFT'))!)

    await waitFor(() => expect(stockApi.getOHLCData).toHaveBeenCalledWith('MSFT', expect.any(String), expect.any(String)))
    await waitFor(() => expect(screen.queryByText('$1,080.00')).toBeNull())
    // 기준가가 없으니 $0.00 확인창을 띄우지 않게 주문 단추를 막음
    expect(submitButton()).toBeDisabled()
  })

  it.each(['0', '.'])('수량이 %s 처럼 0 보다 크지 않으면 주문 단추를 막는다', async (quantity) => {
    renderPage()
    await waitForChart()

    fireEvent.change(screen.getByLabelText('수량'), { target: { value: quantity } })

    expect(submitButton()).toBeDisabled()
  })

  it('정산 전 매수면 접수 문구를 띄우고, 1초 뒤 체결을 다시 물어 정산이 끝났으면 보유 · 거래 · 계좌를 한 번 더 받고 알린다', async () => {
    vi.useFakeTimers({ shouldAdvanceTime: true })
    try {
      vi.mocked(tradeApi.buy).mockResolvedValue({ data: { ...TRADE, status: 'PENDING' } } as never)
      vi.mocked(tradeApi.getTrade).mockResolvedValue({ data: { ...TRADE, status: 'COMPLETED' } } as never)
      const { invalidate } = renderPage()
      await waitForChart()

      await userEvent.click(submitButton())
      await waitFor(() => expect(alertSpy).toHaveBeenCalledWith(expect.stringContaining('매수 주문을 받았습니다.')))
      const refreshes = (domain: string) => invalidate.mock.calls.filter(([filters]) => filters?.queryKey?.[0] === domain).length
      expect(refreshes('portfolio')).toBe(1)
      expect(refreshes('account')).toBe(1)

      await vi.advanceTimersByTimeAsync(1000)

      expect(tradeApi.getTrade).toHaveBeenCalledWith(TRADE.id)
      expect(refreshes('portfolio')).toBe(2)
      expect(refreshes('account')).toBe(2)
      expect(alertSpy).toHaveBeenLastCalledWith(expect.stringContaining('매수 정산이 끝나 보유에 반영했습니다.'))
    } finally {
      vi.useRealTimers()
    }
  })

  it('정산 대기 매수가 취소되면 사유와 함께 실패로 알린다', async () => {
    vi.useFakeTimers({ shouldAdvanceTime: true })
    try {
      vi.mocked(tradeApi.buy).mockResolvedValue({ data: { ...TRADE, status: 'PENDING' } } as never)
      vi.mocked(tradeApi.getTrade).mockResolvedValue({
        data: { ...TRADE, status: 'CANCELLED', cancelReason: 'INSUFFICIENT_BALANCE' },
      } as never)
      renderPage()
      await waitForChart()

      await userEvent.click(submitButton())
      await waitFor(() => expect(alertSpy).toHaveBeenCalled())
      await vi.advanceTimersByTimeAsync(1000)

      expect(errorSpy).toHaveBeenCalledWith(expect.stringContaining('매수가 취소되었습니다('))
    } finally {
      vi.useRealTimers()
    }
  })

  it('완료된 체결이면 보유 조회를 바로 한 번 다시 받고 2초 뒤에는 다시 받지 않는다', async () => {
    vi.useFakeTimers({ shouldAdvanceTime: true })
    try {
      vi.mocked(tradeApi.buy).mockResolvedValue({ data: { ...TRADE, status: 'COMPLETED' } } as never)
      const { invalidate } = renderPage()
      await waitForChart()

      await userEvent.click(submitButton())
      await waitFor(() => expect(alertSpy).toHaveBeenCalled())
      await vi.advanceTimersByTimeAsync(2000)

      expect(invalidate.mock.calls.filter(([filters]) => filters?.queryKey?.[0] === 'portfolio')).toHaveLength(1)
    } finally {
      vi.useRealTimers()
    }
  })

  it('매도로 바꾸면 매도 API 로 보낸다', async () => {
    vi.mocked(tradeApi.sell).mockResolvedValue({ data: { ...TRADE, tradeType: 'SELL' } } as never)
    renderPage()
    await waitForChart()

    await userEvent.click(screen.getAllByRole('button', { name: '매도' })[0])
    await userEvent.click(submitButton())

    await waitFor(() => expect(tradeApi.sell).toHaveBeenCalledWith(expect.objectContaining({ symbol: 'AAPL', priceType: 'CLOSE' }), expect.any(String)))
    expect(tradeApi.buy).not.toHaveBeenCalled()
  })

  it('지정가가 거래일 고가 · 저가 밖이면 막고 범위를 안내한다', async () => {
    renderPage()
    await waitForChart()

    await setLimitPrice('200')
    await userEvent.click(submitButton())

    expect(tradeApi.buy).not.toHaveBeenCalled()
    expect(errorSpy).toHaveBeenCalledTimes(1)
    expect(errorSpy.mock.calls[0][0]).toMatch(/101/)
  })

  it('지정가가 범위 안이면 MANUAL 과 그 가격으로 보낸다', async () => {
    vi.mocked(tradeApi.buy).mockResolvedValue({ data: TRADE } as never)
    renderPage()
    await waitForChart()

    await setLimitPrice('104.5')
    await userEvent.click(submitButton())

    await waitFor(() => expect(tradeApi.buy).toHaveBeenCalledWith(expect.objectContaining({ priceType: 'MANUAL', manualPrice: 104.5 }), expect.any(String)))
    // 지정가는 슬리피지 없이 그 가격에 체결
    const [message] = confirmSpy.mock.calls[0] as [string]
    expect(message).toMatch(/예상 금액 \$.*\(수수료 별도\)/)
  })

  it('서버가 거절하면 서버 문구로 실패를 알린다', async () => {
    vi.mocked(tradeApi.buy).mockRejectedValue(httpError('잔액이 부족합니다'))
    renderPage()
    await waitForChart()

    await userEvent.click(submitButton())

    await waitFor(() => expect(errorSpy).toHaveBeenCalledWith('주문 실패: 잔액이 부족합니다'))
  })

  it('계좌가 없으면 주문 버튼을 막는다', async () => {
    renderPage({ accounts: [] })
    await waitForChart()

    expect(submitButton()).toBeDisabled()
  })

  it('달러 잔액이 부족하다는 오류 코드면 입금 · 환전 안내로 실패를 알린다', async () => {
    vi.mocked(tradeApi.buy).mockRejectedValue(httpError('USD 잔액이 부족합니다.', 'INSUFFICIENT_USD_BALANCE'))
    renderPage()
    await waitForChart()

    await userEvent.click(submitButton())

    await waitFor(() => expect(errorSpy).toHaveBeenCalledWith(
      '주문 실패: 달러 잔액이 부족합니다. 계좌 화면에서 원화를 입금하고 달러로 환전한 뒤 다시 주문하세요'))
  })

  it('계좌가 없으면 첫 주문까지 할 일과 계좌 화면 바로 가기를 보인다', async () => {
    renderPage({ accounts: [] })
    await waitForChart()

    const guide = screen.getByRole('note')
    expect(guide).toHaveTextContent('계좌 만들기')
    expect(guide).toHaveTextContent('원화 입금')
    expect(guide).toHaveTextContent('달러로 환전')
    expect(within(guide).getByRole('link', { name: '계좌 만들러 가기' })).toHaveAttribute('href', '/account')
  })

  it('계좌 목록을 못 받으면 계좌 만들기 안내 대신 오류와 다시 시도를 보인다', async () => {
    const reload = vi.fn()
    renderPage({ accounts: [], accountsState: { error: '계좌 목록을 불러오는데 실패했습니다.', reload } })

    expect(await screen.findByText('계좌 목록을 불러오는데 실패했습니다.')).toBeInTheDocument()
    expect(screen.queryByRole('link', { name: '계좌 만들러 가기' })).toBeNull()
    await userEvent.click(screen.getByRole('button', { name: '다시 시도' }))
    expect(reload).toHaveBeenCalledOnce()
  })

  it('달러가 없는 계좌로 매수하면 입금 · 환전 바로 가기를 보이고 매도로 바꾸면 숨긴다', async () => {
    renderPage({ accounts: [{ accountId: 3, accountName: '연습', usdBalance: 0 }] as never })
    await waitForChart()

    expect(screen.getByRole('note')).toHaveTextContent('달러가 없어 매수할 수 없습니다')
    expect(screen.getByRole('link', { name: '입금 · 환전하러 가기' })).toHaveAttribute('href', '/account')

    await userEvent.click(screen.getAllByRole('button', { name: '매도' })[0])

    expect(screen.queryByRole('note')).toBeNull()
  })

  it('달러가 있는 계좌면 첫 주문 안내를 보이지 않는다', async () => {
    renderPage({ accounts: [{ accountId: 3, accountName: '연습', usdBalance: 100 }] as never })
    await waitForChart()

    expect(screen.queryByRole('note')).toBeNull()
  })

  it('주문 · 거래내역은 탭 목록이고 화살표로 옮기거나 누르면 그 탭 내용을 보인다', async () => {
    const user = userEvent.setup()
    renderPage()
    const tabs = within(screen.getByRole('tablist', { name: '거래 화면' }))

    expect(tabs.getByRole('tab', { name: '주문' })).toHaveAttribute('aria-selected', 'true')
    tabs.getByRole('tab', { name: '주문' }).focus()
    await user.keyboard('{ArrowRight}')

    expect(tabs.getByRole('tab', { name: '거래내역' })).toHaveAttribute('aria-selected', 'true')
    expect(tabs.getByRole('tab', { name: '거래내역' })).toHaveFocus()
    expect(screen.getByRole('tabpanel', { name: '거래내역' })).toHaveTextContent('거래내역 탭')
    await user.click(tabs.getByRole('tab', { name: '주문' }))
    expect(screen.getByRole('tabpanel', { name: '주문' })).toBeInTheDocument()
  })

  it('탭에서 왼쪽 화살표는 처음에서 마지막 탭으로, Home · End 는 처음 · 마지막 탭으로 옮긴다', async () => {
    const user = userEvent.setup()
    renderPage()
    const tabs = within(screen.getByRole('tablist', { name: '거래 화면' }))
    const order = tabs.getByRole('tab', { name: '주문' })
    const history = tabs.getByRole('tab', { name: '거래내역' })

    order.focus()
    await user.keyboard('{ArrowLeft}')
    expect(history).toHaveAttribute('aria-selected', 'true')
    expect(history).toHaveFocus()

    await user.keyboard('{Home}')
    expect(order).toHaveAttribute('aria-selected', 'true')
    expect(order).toHaveFocus()

    await user.keyboard('{End}')
    expect(history).toHaveAttribute('aria-selected', 'true')
    expect(history).toHaveFocus()
    expect(screen.getByRole('tabpanel', { name: '거래내역' })).toHaveTextContent('거래내역 탭')
  })

  it('주문 칸마다 이름표가 이어져 있다', async () => {
    renderPage()
    await waitForChart()

    expect(screen.getByLabelText('계좌')).toHaveValue('3')
    expect(screen.getByLabelText('수량')).toHaveValue('10')
    expect(screen.getByRole('button', { name: /^거래일 / })).toBeInTheDocument()
    fireEvent.change(screen.getByLabelText('주문 유형'), { target: { value: 'limit' } })
    expect(await screen.findByLabelText(/^지정가/)).toHaveAttribute('placeholder', '0.00')
  })
})
