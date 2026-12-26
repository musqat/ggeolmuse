import { describe, it, expect, vi, beforeEach } from 'vitest'
import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { MemoryRouter, Route, Routes, useLocation } from 'react-router-dom'
import { stockApi } from '../services/api'
import Home from './Home'

vi.mock('../services/api', () => ({
  stockApi: { getAllStocksWithPrices: vi.fn(), getCurrentPrices: vi.fn(), getOHLCData: vi.fn() },
}))

const STOCKS = [
  { symbol: 'AAPL', name: 'Apple Inc.', currentPrice: 105, available: true },
  { symbol: 'MSFT', name: 'Microsoft', currentPrice: 420.5, available: true },
  { symbol: 'NVDA', name: 'NVIDIA', currentPrice: 130, available: true },
  { symbol: 'GOOGL', name: 'Alphabet', currentPrice: 170.25, available: true },
  { symbol: 'AMZN', name: 'Amazon', currentPrice: 190, available: true },
]
const OHLC = [
  { date: '2026-10-08', closePrice: 100, adjustedClose: 100 },
  { date: '2026-10-09', closePrice: 105, adjustedClose: 105 },
]

// 이동한 경로
function Where() {
  return <p>{useLocation().pathname}</p>
}

function renderHome() {
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } })
  render(
    <QueryClientProvider client={client}>
      <MemoryRouter>
        <Routes>
          <Route path="/" element={<Home />} />
          <Route path="*" element={<Where />} />
        </Routes>
      </MemoryRouter>
    </QueryClientProvider>
  )
}

beforeEach(() => {
  vi.clearAllMocks()
  vi.mocked(stockApi.getAllStocksWithPrices).mockResolvedValue({ data: { content: STOCKS } } as never)
  vi.mocked(stockApi.getCurrentPrices).mockResolvedValue({
    data: { MSFT: { changePercent: 1.2 }, NVDA: { changePercent: -0.5 } },
  } as never)
  vi.mocked(stockApi.getOHLCData).mockResolvedValue({ data: OHLC } as never)
})

describe('Home', () => {
  it('시총 1위는 큰 칸에 종가 날짜와 등락을, 2 ~ 5위는 목록에 값과 등락을 보인다', async () => {
    renderHome()

    expect(await screen.findByText('AAPL · 10월 9일 종가')).toBeInTheDocument()
    // 100 → 105
    expect(screen.getByText('▲ 5.00%')).toBeInTheDocument()
    expect(screen.getByText('$420.50')).toBeInTheDocument()
    expect(await screen.findByText('▲ 1.20%')).toBeInTheDocument()
    expect(screen.getByText('▼ 0.50%')).toBeInTheDocument()
  })

  it('등락률을 못 받은 종목은 오른 표시 대신 대시를 보인다', async () => {
    renderHome()

    const google = await screen.findByRole('link', { name: /GOOGL/ })
    expect(google).toHaveTextContent(/-$/)
    expect(google.querySelector('.text-gain, .bg-gain')).toBeNull()
  })

  it('배당락일에도 시총 1위 등락은 수정 종가가 아니라 종가로 센다', async () => {
    vi.mocked(stockApi.getOHLCData).mockResolvedValue({
      data: [
        { date: '2026-10-08', closePrice: 100, adjustedClose: 98 },
        { date: '2026-10-09', closePrice: 99, adjustedClose: 99 },
      ],
    } as never)
    renderHome()

    expect(await screen.findByText('▼ 1.00%')).toBeInTheDocument()
  })

  it('오른 등락은 수익 색, 내린 등락은 손실 색이다', async () => {
    renderHome()

    expect(await screen.findByText('▲ 5.00%')).toHaveClass('text-gain')
    expect(await screen.findByText('▲ 1.20%')).toHaveClass('text-gain')
    expect(screen.getByText('▼ 0.50%')).toHaveClass('text-loss')
  })

  it('거래할 수 없거나 가격이 없는 종목은 뺀다', async () => {
    vi.mocked(stockApi.getAllStocksWithPrices).mockResolvedValue({
      data: {
        content: [
          STOCKS[0],
          { symbol: 'XYZ', name: 'Delisted', currentPrice: 10, available: false },
          { symbol: 'NOP', name: 'No Price', currentPrice: null, available: true },
          STOCKS[1],
        ],
      },
    } as never)
    renderHome()

    expect(await screen.findByText('$420.50')).toBeInTheDocument()
    expect(screen.queryByText('XYZ')).toBeNull()
    expect(screen.queryByText('NOP')).toBeNull()
  })

  it('시세를 못 받으면 자리 표시 넷과 대시를 보인다', async () => {
    vi.mocked(stockApi.getAllStocksWithPrices).mockRejectedValue(new Error('down'))
    renderHome()

    expect(await screen.findByText('시총 1위')).toBeInTheDocument()
    for (const symbol of ['AAPL', 'MSFT', 'GOOGL', 'AMZN']) {
      expect(screen.getByText(symbol)).toBeInTheDocument()
    }
    // 큰 칸 하나 + 목록 넷의 값 · 등락
    expect(screen.getAllByText('-')).toHaveLength(9)
  })

  it('시세를 못 받으면 자리 표시와 함께 실패와 다시 시도를 보이고 다시 시도하면 다시 받는다', async () => {
    vi.mocked(stockApi.getAllStocksWithPrices).mockRejectedValue(new Error('down'))
    renderHome()

    expect(await screen.findByRole('alert')).toHaveTextContent('시세를 불러오지 못했습니다')

    vi.mocked(stockApi.getAllStocksWithPrices).mockResolvedValue({ data: { content: STOCKS } } as never)
    await userEvent.click(screen.getByRole('button', { name: '다시 시도' }))

    expect(await screen.findByText('Microsoft')).toBeInTheDocument()
    expect(screen.queryByRole('alert')).toBeNull()
  })

  it('목록 종목을 누르면 그 종목 차트로 간다', async () => {
    const user = userEvent.setup()
    renderHome()

    await user.click(await screen.findByText('MSFT'))

    expect(screen.getByText('/charts/MSFT')).toBeInTheDocument()
  })

  it('목록 종목과 플랫폼 기능 칸은 그 화면으로 가는 링크다', async () => {
    renderHome()

    expect(await screen.findByRole('link', { name: /MSFT/ })).toHaveAttribute('href', '/charts/MSFT')
    expect(screen.getByRole('link', { name: /캔들스틱 차트 분석/ })).toHaveAttribute('href', '/charts/AAPL')
    expect(screen.getByRole('link', { name: /전략 백테스트/ })).toHaveAttribute('href', '/backtest')
    expect(screen.getByRole('link', { name: /모의 매매/ })).toHaveAttribute('href', '/trading')
    expect(screen.getByRole('link', { name: /보유 종목 현황/ })).toHaveAttribute('href', '/portfolio')
    expect(screen.getByRole('link', { name: /계좌 관리/ })).toHaveAttribute('href', '/account')
  })

  it('시세는 매일 종가 갱신, 모의 매매는 과거 날짜 체결이라고 적고 실시간 · 시장가 · 거래확인은 없음', () => {
    renderHome()

    expect(screen.getByText('매일 종가 갱신')).toBeInTheDocument()
    expect(screen.getByText('과거 날짜를 골라 그날 시가 · 고가 · 저가 · 종가나 지정가로 체결')).toBeInTheDocument()
    expect(screen.queryByText(/실시간|시장가|거래확인/)).toBeNull()
  })

  it.each([
    ['종목 둘러보기', '/stocks'],
    ['매매 해보기', '/trading'],
    ['백테스트 해보기', '/backtest'],
  ])('%s 링크는 %s 로 간다', async (label, path) => {
    const user = userEvent.setup()
    renderHome()

    await user.click(screen.getByRole('link', { name: label }))

    expect(screen.getByText(path)).toBeInTheDocument()
  })
})
