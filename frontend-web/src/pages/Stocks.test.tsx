import { describe, it, expect, vi, beforeEach } from 'vitest'
import { render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { MemoryRouter, useLocation } from 'react-router-dom'
import Stocks from './Stocks'
import { stockApi } from '../services/api'
import { expectRowCards } from '../test/rowCards'

vi.mock('../services/api', () => ({ stockApi: { getAllStocksWithPrices: vi.fn() } }))

const getAllStocksWithPrices = vi.mocked(stockApi.getAllStocksWithPrices)

const stock = (symbol: string, dividendYieldPercent: number | null) => ({
  symbol,
  name: `${symbol} Inc`,
  assetType: 'EQUITY',
  marketCap: 1_000_000_000,
  currentPrice: 100,
  date: '2026-10-19',
  available: true,
  dividendYieldPercent,
})

const page = (content: ReturnType<typeof stock>[], totalPages = 1) =>
  ({ data: { content, totalPages, totalElements: content.length * totalPages } }) as never

function renderStocks(path = '/stocks') {
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } })
  render(
    <QueryClientProvider client={client}>
      <MemoryRouter initialEntries={[path]}>
        <Stocks />
        <Address />
      </MemoryRouter>
    </QueryClientProvider>
  )
}

const Address = () => <output data-testid="address">{useLocation().search}</output>

beforeEach(() => {
  getAllStocksWithPrices.mockReset()
})

describe('Stocks 주소', () => {
  it('주소의 페이지 · 종류 · 정렬로 목록을 받는다(뒤로 가기로 돌아온 때)', async () => {
    getAllStocksWithPrices.mockResolvedValue(page([stock('SCHD', 3)], 5))
    renderStocks('/stocks?page=3&type=ETF&sort=dividendYield')

    await screen.findByText('SCHD')
    expect(getAllStocksWithPrices).toHaveBeenCalledWith(2, 50, 'ETF', 'dividendYield')
    expect(screen.getByRole('button', { name: '3' })).toHaveAttribute('aria-current', 'page')
  })

  it('종류를 바꾸면 주소에 남기고 첫 페이지로 간다', async () => {
    getAllStocksWithPrices.mockResolvedValue(page([stock('SCHD', 3)], 5))
    renderStocks('/stocks?page=3')
    await screen.findByText('SCHD')

    await userEvent.click(screen.getByRole('button', { name: 'ETF' }))

    expect(screen.getByTestId('address')).toHaveTextContent('?type=ETF')
    expect(getAllStocksWithPrices).toHaveBeenLastCalledWith(0, 50, 'ETF', 'marketCap')
  })

  it('모르는 값이 든 주소면 처음 목록을 받는다', async () => {
    getAllStocksWithPrices.mockResolvedValue(page([stock('AAPL', 1)]))
    renderStocks('/stocks?page=-4&type=X&sort=y')

    await screen.findByText('AAPL')
    expect(getAllStocksWithPrices).toHaveBeenCalledWith(0, 50, undefined, 'marketCap')
  })
})

describe('Stocks 필터', () => {
  it('고른 종류 단추만 눌림으로 알린다', async () => {
    getAllStocksWithPrices.mockResolvedValue(page([stock('AAPL', 0.4)]))
    renderStocks()
    expect(await screen.findByRole('button', { name: '전체' })).toHaveAttribute('aria-pressed', 'true')

    await userEvent.click(screen.getByRole('button', { name: 'ETF' }))

    expect(screen.getByRole('button', { name: '전체' })).toHaveAttribute('aria-pressed', 'false')
    expect(screen.getByRole('button', { name: 'ETF' })).toHaveAttribute('aria-pressed', 'true')
  })
})

describe('Stocks 종목 줄', () => {
  it('종목 이름은 그 종목 차트로 가는 링크다', async () => {
    getAllStocksWithPrices.mockResolvedValue(page([stock('AAPL', 0.4)]))
    renderStocks()

    expect(await screen.findByRole('link', { name: /AAPL Inc/ })).toHaveAttribute('href', '/charts/AAPL')
  })
})

describe('Stocks 휴대폰 너비', () => {
  it('줄마다 카드로 보이고 둘째 칸부터 머리줄 이름을 칸 이름으로 둠', async () => {
    getAllStocksWithPrices.mockResolvedValue(page([stock('AAPL', 0.45), stock('MSFT', null)]))
    renderStocks()

    await screen.findByText('AAPL Inc')
    expectRowCards(screen.getByRole('table'))
  })
})

describe('Stocks 정렬과 배당수익률', () => {
  it('처음에는 시가총액 순으로 받고, 배당수익률 열에 값을 소수 둘째 자리 % 로, 없으면 - 로 보여 준다', async () => {
    getAllStocksWithPrices.mockResolvedValue(page([stock('AAPL', 0.4), stock('NVDA', null)]))
    renderStocks()

    const aapl = (await screen.findByText('AAPL')).closest('tr')!
    expect(within(aapl).getByText('0.40%')).toBeInTheDocument()
    expect(within(screen.getByText('NVDA').closest('tr')!).getByText('-')).toBeInTheDocument()
    expect(screen.getByRole('columnheader', { name: '배당수익률' })).toBeInTheDocument()
    expect(getAllStocksWithPrices).toHaveBeenLastCalledWith(0, 50, undefined, 'marketCap')
  })

  it('배당수익률 높은 순을 고르면 첫 페이지부터 그 기준으로 다시 받는다', async () => {
    getAllStocksWithPrices.mockResolvedValue(page([stock('AAPL', 0.4)], 3))
    renderStocks()
    await screen.findByText('AAPL')
    await userEvent.click(screen.getByRole('button', { name: '2' }))
    await waitFor(() => expect(getAllStocksWithPrices).toHaveBeenLastCalledWith(1, 50, undefined, 'marketCap'))

    await userEvent.selectOptions(screen.getByLabelText('정렬'), '배당수익률 높은 순')

    await waitFor(() => expect(getAllStocksWithPrices).toHaveBeenLastCalledWith(0, 50, undefined, 'dividendYield'))
  })

  it('정렬을 바꿔 다시 받는 동안 받아 둔 목록을 흐리게 두고, 받으면 새 목록으로 바꾼다', async () => {
    let arrive: (value: never) => void = () => {}
    getAllStocksWithPrices
      .mockResolvedValueOnce(page([stock('AAPL', 0.4)]))
      .mockReturnValueOnce(new Promise<never>((resolve) => { arrive = resolve }))
    renderStocks()
    await screen.findByText('AAPL')

    await userEvent.selectOptions(screen.getByLabelText('정렬'), '배당수익률 높은 순')
    expect(screen.getByText('AAPL')).toBeInTheDocument()
    expect(screen.getByRole('table')).toHaveAttribute('aria-busy', 'true')
    expect(screen.queryByText('시장 데이터를 불러오는 중입니다...')).toBeNull()

    arrive(page([stock('KO', 3.1)]))
    expect(await screen.findByText('KO')).toBeInTheDocument()
    expect(screen.queryByText('AAPL')).toBeNull()
    expect(screen.getByRole('table')).toHaveAttribute('aria-busy', 'false')
  })

  it('데이터 갱신 날짜는 목록에서 가장 늦은 시세 날짜를 보여 준다', async () => {
    getAllStocksWithPrices.mockResolvedValue(page([{ ...stock('KO', 3.1), date: '2026-10-17' }, stock('AAPL', 0.4)]))
    renderStocks()

    expect(await screen.findByText(/데이터 갱신: 2026년 10월 19일/)).toBeInTheDocument()
  })
})

describe('Stocks 불러오는 중', () => {
  it('처음 목록을 받는 동안 다른 화면과 같은 크기의 불러오는 중 표시를 보인다', () => {
    getAllStocksWithPrices.mockReturnValue(new Promise(() => {}) as never)
    renderStocks()

    expect(screen.getByRole('status', { name: '불러오는 중' })).toHaveClass('h-12')
    expect(screen.getByText('시장 데이터를 불러오는 중입니다...')).toBeInTheDocument()
  })
})
