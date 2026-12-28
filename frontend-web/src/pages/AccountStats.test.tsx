import { describe, it, expect, vi, beforeEach } from 'vitest'
import { render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { MemoryRouter } from 'react-router-dom'
import {
  accountsApi,
  portfolioApi,
  type DividendStatsResponse,
  type FxStatsResponse,
  type MarketComparisonResponse,
  type ProfitDetailResponse,
  type ProfitFlowResponse,
  type SymbolContributionResponse,
  type TradingHabitsResponse,
} from '../services/api'
import { useAuth } from '../hooks/useAuth'
import { readCharts } from '../test/readCharts'
import AccountStats from './AccountStats'

vi.mock('recharts', () => import('../test/rechartsProbe'))
vi.mock('../services/api', () => ({
  accountsApi: { getAccounts: vi.fn(), getAccountBalance: vi.fn() },
  portfolioApi: {
    getPortfolioSummary: vi.fn(),
    getProfitFlow: vi.fn(),
    getProfitDetail: vi.fn(),
    getSymbolContributions: vi.fn(),
    getDividendStats: vi.fn(),
    getFxStats: vi.fn(),
    getTradingHabits: vi.fn(),
    getMarketComparison: vi.fn(),
  },
}))
vi.mock('../components/account/stats/StatsBarChart', () => ({ StatsBarChart: () => <i data-testid="bars" /> }))
vi.mock('../hooks/useAuth', () => ({ useAuth: vi.fn() }))

const FLOW: ProfitFlowResponse = {
  points: [
    { date: '2026-07-01', profitKrw: 100_000, investedKrw: 2_000_000 },
    { date: '2026-07-02', profitKrw: 400_000, investedKrw: 2_000_000 },
    { date: '2026-07-03', profitKrw: -50_000, investedKrw: 2_500_000 },
    { date: '2026-07-06', profitKrw: 250_000, investedKrw: 2_500_000 },
  ],
  best: { date: '2026-07-02', profitKrw: 400_000, investedKrw: 2_000_000 },
  worst: { date: '2026-07-03', profitKrw: -50_000, investedKrw: 2_500_000 },
  currentProfitKrw: 250_000,
}

const EMPTY: ProfitFlowResponse = {
  points: [], best: null, worst: null, currentProfitKrw: 0,
}

const DETAIL: ProfitDetailResponse = {
  monthly: [{ month: '2026-07', profitKrw: 250_000 }],
  realizedKrw: 0,
  unrealizedKrw: 230_000,
  sales: [],
  holdings: [
    {
      symbol: 'AAPL', quantity: 10, averagePriceUsd: 180, closeUsd: 198.5, closeDate: '2026-07-06',
      unrealizedUsd: 185, unrealizedKrw: 230_000, returnPercent: 10.28,
    },
  ],
}

const SYMBOLS: SymbolContributionResponse = {
  totalKrw: 250_000,
  symbols: [
    {
      symbol: 'AAPL', realizedKrw: 0, unrealizedKrw: 250_000, dividendKrw: 0, feeKrw: 0,
      totalKrw: 250_000, sharePercent: 100, held: true,
    },
  ],
}

const DIVIDENDS: DividendStatsResponse = {
  netKrw: 5_482, netUsd: 4.12, grossUsd: 4.85, taxUsd: 0.73, payoutCount: 1,
  monthly: [{ month: '2026-07', netUsd: 4.12, netKrw: 5_482 }],
  symbols: [{ symbol: 'KO', netUsd: 4.12, netKrw: 5_482, payoutCount: 1, sharePercent: 100 }],
  payouts: [
    {
      exDate: '2026-07-02', accountId: 3, symbol: 'KO', shares: 10, dividendPerShareUsd: 0.485,
      grossUsd: 4.85, taxUsd: 0.73, netUsd: 4.12, fxRate: 1330.5, netKrw: 5_482,
    },
  ],
}

const FX: FxStatsResponse = {
  fxEffectKrw: 50_000, currentRate: 1350, averageRate: 1300, heldUsd: 1000,
  krwToUsdKrw: 1_300_000, usdToKrwUsd: 0, exchangeCount: 1,
  exchanges: [
    {
      date: '2026-07-01', accountId: 3, direction: 'KRW_TO_USD', krwAmount: 1_300_000, usdAmount: 1000,
      rate: 1300, marketRate: 1310, effectKrw: 50_000,
    },
  ],
}

const HABITS: TradingHabitsResponse = {
  buyCount: 2, sellCount: 1, tradingDays: 2, averageHoldingDays: 5, winCount: 1, lossCount: 0, winRatePercent: 100,
  weekdays: [
    { weekday: 'MONDAY', count: 1 }, { weekday: 'TUESDAY', count: 0 }, { weekday: 'WEDNESDAY', count: 2 },
    { weekday: 'THURSDAY', count: 0 }, { weekday: 'FRIDAY', count: 0 }, { weekday: 'SATURDAY', count: 0 },
    { weekday: 'SUNDAY', count: 0 },
  ],
  topSymbols: [{ symbol: 'AAPL', tradeCount: 3, buyCount: 2, sellCount: 1, amountUsd: 5_955 }],
  nonClosePrices: [
    { priceType: 'OPEN', count: 0 }, { priceType: 'HIGH', count: 0 }, { priceType: 'LOW', count: 0 },
    { priceType: 'MANUAL', count: 0 },
  ],
  unrecordedPriceCount: 0,
}

const MARKET: MarketComparisonResponse = {
  symbol: 'SPY',
  points: [
    { date: '2026-07-01', profitKrw: 40_000 },
    { date: '2026-07-02', profitKrw: 150_000 },
    { date: '2026-07-03', profitKrw: 120_000 },
    { date: '2026-07-06', profitKrw: 310_000 },
  ],
  currentProfitKrw: 310_000,
}

function renderPage() {
  vi.mocked(useAuth).mockReturnValue({ isAuthenticated: true } as never)
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } })
  render(
    <QueryClientProvider client={client}>
      <MemoryRouter>
        <AccountStats />
      </MemoryRouter>
    </QueryClientProvider>
  )
}

const stat = (label: string) => document.querySelector(`[data-stat="${label}"]`)
const statLabels = () => [...document.querySelectorAll('[data-stat]')].map((element) => element.getAttribute('data-stat'))

beforeEach(() => {
  vi.clearAllMocks()
  vi.mocked(accountsApi.getAccounts).mockResolvedValue({
    data: [
      { accountId: 3, accountName: '연습', krwBalance: 1_000_000, usdBalance: 100 },
      { accountId: 5, accountName: '배당', krwBalance: 500_000, usdBalance: 0 },
    ],
  } as never)
  vi.mocked(accountsApi.getAccountBalance).mockResolvedValue({ data: { currentExchangeRate: 1350 } } as never)
  vi.mocked(portfolioApi.getPortfolioSummary).mockResolvedValue({
    data: {
      totalCurrentValue: 250,
      holdings: [
        { accountId: 3, currentValue: 200 },
        { accountId: 5, currentValue: 50 },
      ],
    },
  } as never)
  vi.mocked(portfolioApi.getProfitFlow).mockResolvedValue({ data: FLOW } as never)
  vi.mocked(portfolioApi.getProfitDetail).mockResolvedValue({ data: DETAIL } as never)
  vi.mocked(portfolioApi.getSymbolContributions).mockResolvedValue({ data: SYMBOLS } as never)
  vi.mocked(portfolioApi.getDividendStats).mockResolvedValue({ data: DIVIDENDS } as never)
  vi.mocked(portfolioApi.getFxStats).mockResolvedValue({ data: FX } as never)
  vi.mocked(portfolioApi.getTradingHabits).mockResolvedValue({ data: HABITS } as never)
  vi.mocked(portfolioApi.getMarketComparison).mockResolvedValue({ data: MARKET } as never)
})

describe('AccountStats', () => {
  it('계좌 정보를 못 받으면 ₩0 대신 오류를 보이고, 다시 시도하면 통계를 보인다', async () => {
    vi.mocked(accountsApi.getAccounts).mockRejectedValueOnce(new Error('503'))
    renderPage()

    expect(await screen.findByText('계좌 정보를 불러오는데 실패했습니다.')).toBeInTheDocument()
    expect(screen.queryByText('₩0')).toBeNull()
    await userEvent.click(screen.getByRole('button', { name: '다시 시도' }))

    expect(await screen.findByText('+₩250,000')).toBeInTheDocument()
  })

  it('처음에는 전체 계좌 · 전체 기간 수익 흐름을 불러 총자산 · 현재 수익, 최고 · 최저 수익을 그 날짜 원금 대비 % 와 함께 보인다', async () => {
    renderPage()

    expect(await screen.findByText('+₩250,000')).toBeInTheDocument()
    expect(portfolioApi.getProfitFlow).toHaveBeenCalledWith('all', 'ALL')
    expect(statLabels()).toEqual(['오늘 총자산', '현재 수익', '최고 수익', '최저 수익'])
    expect(stat('현재 수익')).toHaveTextContent('현재 수익+₩250,000(+10.00%)2026-07-06 기준 · 최대 원금 ₩2,500,000(그날 환율)')
    expect(stat('최고 수익')).toHaveTextContent('최고 수익+₩400,000(+20.00%)2026-07-02 · 최대 원금 ₩2,000,000(그날 환율)')
    expect(stat('최저 수익')).toHaveTextContent('최저 수익-₩50,000(-2.00%)2026-07-03 · 최대 원금 ₩2,500,000(그날 환율)')
    expect(screen.getByRole('tab', { name: '수익' })).toHaveAttribute('aria-selected', 'true')
    expect(screen.getByRole('button', { name: '전체' })).toHaveAttribute('aria-pressed', 'true')
  })

  it('오늘 총자산은 전체 계좌면 계좌 화면 총자산과 계좌 수, 계좌 하나면 그 계좌 현금과 보유 평가액과 계좌 이름이다', async () => {
    const user = userEvent.setup()
    renderPage()

    // 1,000,000 + 100 × 1,350 + 500,000 + 250 × 1,350
    await waitFor(() => expect(stat('오늘 총자산')).toHaveTextContent('오늘 총자산2개 계좌₩1,972,500현금 + 보유 평가액'))
    await user.selectOptions(screen.getByLabelText('계좌'), '연습')

    // 1,000,000 + 100 × 1,350 + 200 × 1,350
    expect(stat('오늘 총자산')).toHaveTextContent('오늘 총자산연습₩1,405,000현금 + 보유 평가액')
    await waitFor(() => expect(portfolioApi.getProfitFlow).toHaveBeenLastCalledWith(3, 'ALL'))
  })

  it('보유 평가액을 못 받으면 오늘 총자산이 현금만이라고 적는다', async () => {
    vi.mocked(portfolioApi.getPortfolioSummary).mockRejectedValue(new Error('down'))
    renderPage()

    await waitFor(() => expect(stat('오늘 총자산')).toHaveTextContent('현금만(보유 평가액을 못 받음)'))
  })

  it.each([
    ['대체 환율로 셌으면 임시 환율', () => vi.mocked(accountsApi.getAccountBalance).mockResolvedValue({ data: { currentExchangeRate: 1350, exchangeRateFallback: true } } as never), '임시 환율 ₩1,350.00/USD'],
    ['환율을 못 받으면 ₩0 대신 못 냈다', () => vi.mocked(accountsApi.getAccountBalance).mockRejectedValue(new Error('503')), '-환율을 불러오지 못해 계산하지 못했습니다'],
  ])('%s고 오늘 총자산에 적는다', async (_, arrange, text) => {
    vi.spyOn(console, 'warn').mockImplementation(() => {})
    arrange()
    renderPage()

    await waitFor(() => expect(stat('오늘 총자산')).toHaveTextContent(text))
  })

  it('넣은 원금이 없으면(원금 0) % 와 원금 없이 날짜만 보인다', async () => {
    vi.mocked(portfolioApi.getProfitFlow).mockResolvedValue({
      data: { ...FLOW, worst: { date: '2026-07-03', profitKrw: -50_000, investedKrw: 0 } },
    } as never)
    renderPage()

    await waitFor(() => expect(stat('최저 수익')).toHaveTextContent('최저 수익-₩50,0002026-07-03'))
    expect(stat('최저 수익')).not.toHaveTextContent('%')
    expect(stat('최저 수익')).not.toHaveTextContent('원금')
  })

  it('기간을 바꾸면 그 기간으로 다시 묻는다', async () => {
    const user = userEvent.setup()
    renderPage()
    await screen.findByText('+₩250,000')

    await user.click(screen.getByRole('button', { name: '1달' }))

    expect(screen.getByRole('button', { name: '1달' })).toHaveAttribute('aria-pressed', 'true')
    await waitFor(() => expect(portfolioApi.getProfitFlow).toHaveBeenLastCalledWith('all', '1M'))
  })

  it('수익 흐름이 없으면 그래프 대신 거래 화면으로 가는 안내를 보인다', async () => {
    vi.mocked(portfolioApi.getProfitFlow).mockResolvedValue({ data: EMPTY } as never)
    renderPage()

    expect(await screen.findByText('아직 수익 흐름이 없습니다')).toBeInTheDocument()
    expect(screen.getByRole('link', { name: '거래하러 가기' })).toHaveAttribute('href', '/trading')
    expect(screen.queryByTestId('line-chart')).toBeNull()
    expect(stat('현재 수익')).toHaveTextContent(/^현재 수익-$/)
    expect(stat('최고 수익')).toHaveTextContent(/^최고 수익-$/)
    expect(stat('최저 수익')).toHaveTextContent(/^최저 수익-$/)
  })

  it('수익 흐름을 못 받으면 오류와 다시 시도 단추를 보인다', async () => {
    const user = userEvent.setup()
    vi.mocked(portfolioApi.getProfitFlow).mockRejectedValueOnce(new Error('503'))
    renderPage()

    expect(await screen.findByText('수익 흐름을 불러오지 못했습니다')).toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: '다시 시도' }))

    expect(await screen.findByText('+₩250,000')).toBeInTheDocument()
    expect(portfolioApi.getProfitFlow).toHaveBeenCalledTimes(2)
  })

  it('주제 탭은 수익 · 종목 · 배당 · 환율 · 거래 패턴이고 처음에는 수익 패널만 열어 수익 내역만 묻는다', async () => {
    renderPage()

    const panel = await screen.findByRole('tabpanel')
    expect(screen.getAllByRole('tab').map((tab) => tab.textContent)).toEqual(['수익', '종목', '배당', '환율', '거래 패턴'])
    expect(screen.getByRole('tab', { name: '수익' })).toHaveAttribute('tabindex', '0')
    expect(screen.getByRole('tab', { name: '수익' })).toHaveAttribute('aria-controls', 'stats-panel-profit')
    expect(screen.getByRole('tab', { name: '종목' })).toHaveAttribute('tabindex', '-1')
    expect(screen.getByRole('tab', { name: '종목' })).toHaveAttribute('aria-selected', 'false')
    expect(screen.getByRole('tab', { name: '종목' })).not.toHaveAttribute('aria-controls')
    expect(panel).toHaveAttribute('id', 'stats-panel-profit')
    expect(panel).toHaveAttribute('aria-labelledby', 'stats-tab-profit')
    expect(panel).toHaveAttribute('tabindex', '0')
    await waitFor(() => expect(portfolioApi.getProfitDetail).toHaveBeenCalledWith('all', 'ALL'))
    expect(portfolioApi.getSymbolContributions).not.toHaveBeenCalled()
    expect(portfolioApi.getDividendStats).not.toHaveBeenCalled()
    expect(portfolioApi.getFxStats).not.toHaveBeenCalled()
    expect(portfolioApi.getTradingHabits).not.toHaveBeenCalled()
  })

  it('종목 탭을 누르면 종목 패널로 바뀌어 종목별 기여를 묻고 수익 흐름 그래프는 그대로 보인다', async () => {
    const user = userEvent.setup()
    renderPage()
    await screen.findByText('+₩250,000')

    await user.click(screen.getByRole('tab', { name: '종목' }))

    expect(screen.getByRole('tab', { name: '종목' })).toHaveAttribute('aria-selected', 'true')
    expect(screen.getByRole('tab', { name: '수익' })).toHaveAttribute('aria-selected', 'false')
    expect(screen.getByRole('tabpanel')).toHaveAttribute('id', 'stats-panel-symbols')
    await waitFor(() => expect(stat('기간 수익')).toHaveTextContent('기간 수익+₩250,000'))
    expect(portfolioApi.getSymbolContributions).toHaveBeenCalledWith('all', 'ALL')
    expect(screen.getByTestId('line-chart')).toBeInTheDocument()
    expect(stat('오늘 총자산')).toBeNull()
  })

  it('왼쪽 · 오른쪽 화살표로 옆 탭을 고르고 초점도 그 탭으로 옮기며 양 끝에서는 반대쪽 끝으로 간다', async () => {
    const user = userEvent.setup()
    renderPage()
    await screen.findByText('+₩250,000')
    screen.getByRole('tab', { name: '수익' }).focus()

    for (const [key, name] of [
      ['{ArrowRight}', '종목'],
      ['{ArrowRight}', '배당'],
      ['{ArrowRight}', '환율'],
      ['{ArrowRight}', '거래 패턴'],
      ['{ArrowRight}', '수익'],
      ['{ArrowLeft}', '거래 패턴'],
      ['{ArrowLeft}', '환율'],
    ]) {
      await user.keyboard(key)
      expect(screen.getByRole('tab', { name })).toHaveAttribute('aria-selected', 'true')
      expect(screen.getByRole('tab', { name })).toHaveFocus()
    }
  })

  it('배당 · 환율 탭을 누르면 그 패널로 바뀌어 배당과 환율 효과를 묻는다', async () => {
    const user = userEvent.setup()
    renderPage()
    await screen.findByText('+₩250,000')

    await user.click(screen.getByRole('tab', { name: '배당' }))

    expect(screen.getByRole('tabpanel')).toHaveAttribute('id', 'stats-panel-dividends')
    await waitFor(() => expect(stat('받은 배당')).toHaveTextContent('받은 배당세후₩5,482$4.12'))
    expect(portfolioApi.getDividendStats).toHaveBeenCalledWith('all', 'ALL')
    expect(portfolioApi.getFxStats).not.toHaveBeenCalled()

    await user.click(screen.getByRole('tab', { name: '환율' }))

    expect(screen.getByRole('tabpanel')).toHaveAttribute('id', 'stats-panel-fx')
    await waitFor(() => expect(stat('환율 효과')).toHaveTextContent('환율 효과+₩50,000전체 기간'))
    expect(portfolioApi.getFxStats).toHaveBeenCalledWith('all', 'ALL')
    expect(screen.getByTestId('line-chart')).toBeInTheDocument()
  })

  it('환율 효과를 못 받으면 환율 패널만 오류를 보이고 그래프와 다른 탭은 그대로 보인다', async () => {
    const user = userEvent.setup()
    vi.mocked(portfolioApi.getFxStats).mockRejectedValue(new Error('502'))
    renderPage()
    await screen.findByText('+₩250,000')

    await user.click(screen.getByRole('tab', { name: '환율' }))

    expect(await screen.findByText('환율 효과를 불러오지 못했습니다')).toBeInTheDocument()
    expect(screen.getByTestId('line-chart')).toBeInTheDocument()

    await user.click(screen.getByRole('tab', { name: '배당' }))

    await waitFor(() => expect(stat('받은 배당')).toHaveTextContent('받은 배당세후₩5,482$4.12'))
    expect(screen.queryByText('환율 효과를 불러오지 못했습니다')).toBeNull()
  })

  it('거래 패턴 탭을 누르면 그 패널로 바뀌어 거래 패턴을 묻고 수익 흐름 그래프는 그대로 보인다', async () => {
    const user = userEvent.setup()
    renderPage()
    await screen.findByText('+₩250,000')

    await user.click(screen.getByRole('tab', { name: '거래 패턴' }))

    expect(screen.getByRole('tab', { name: '거래 패턴' })).toHaveAttribute('aria-selected', 'true')
    expect(screen.getByRole('tabpanel')).toHaveAttribute('id', 'stats-panel-habits')
    await waitFor(() => expect(stat('거래 횟수')).toHaveTextContent('거래 횟수매수 2회 · 매도 1회'))
    expect(portfolioApi.getTradingHabits).toHaveBeenCalledWith('all', 'ALL')
    expect(screen.getByTestId('line-chart')).toBeInTheDocument()
  })

  it('기간을 바꾸면 고른 탭도 그 기간으로 다시 묻는다', async () => {
    const user = userEvent.setup()
    renderPage()
    await user.click(await screen.findByRole('tab', { name: '종목' }))

    await user.click(screen.getByRole('button', { name: '1달' }))

    await waitFor(() => expect(portfolioApi.getSymbolContributions).toHaveBeenLastCalledWith('all', '1M'))
    expect(portfolioApi.getProfitFlow).toHaveBeenLastCalledWith('all', '1M')
  })

  it('전체 계좌의 지급 내역 · 환전 기록 표는 계좌 목록의 이름으로 계좌 칸을 채운다', async () => {
    const user = userEvent.setup()
    renderPage()
    await screen.findByText('+₩250,000')

    await user.click(screen.getByRole('tab', { name: '배당' }))
    await user.click(await screen.findByRole('button', { name: /자세히 펼치기/ }))

    expect(within(screen.getByRole('table', { name: '지급 내역' })).getByText('연습')).toBeInTheDocument()

    await user.click(screen.getByRole('tab', { name: '환율' }))
    await user.click(await screen.findByRole('button', { name: /자세히 펼치기/ }))

    expect(within(screen.getByRole('table', { name: '환전 기록' })).getByText('연습')).toBeInTheDocument()
  })

  it('S&P 500 비교는 꺼진 채 시작해 시장 비교를 묻지 않고, 켜면 같은 계좌 · 기간으로 물어 SPY 선과 비교 한 줄을 보인다', async () => {
    const user = userEvent.setup()
    renderPage()

    const button = await screen.findByRole('button', { name: 'S&P 500 비교' })
    expect(button).toHaveAttribute('aria-pressed', 'false')
    expect(portfolioApi.getMarketComparison).not.toHaveBeenCalled()

    await user.click(button)

    expect(button).toHaveAttribute('aria-pressed', 'true')
    expect(await screen.findByText(/같은 날짜에 같은 돈을/)).toHaveTextContent(
      '같은 날짜에 같은 돈을 S&P 500(SPY)에 넣었다면 +₩310,000 (내 계좌보다 +₩60,000)'
    )
    expect(portfolioApi.getMarketComparison).toHaveBeenCalledWith('all', 'ALL')
    expect(readCharts()[0].lines).toEqual(['profitKrw:내 계좌', 'marketKrw:S&P 500'])
  })

  it('켠 S&P 500 비교는 기간 · 탭을 바꿔도 켜진 채 그 기간으로 다시 묻는다', async () => {
    const user = userEvent.setup()
    renderPage()
    await user.click(await screen.findByRole('button', { name: 'S&P 500 비교' }))
    await screen.findByText(/같은 날짜에 같은 돈을/)

    await user.click(screen.getByRole('button', { name: '1달' }))
    await user.click(screen.getByRole('tab', { name: '종목' }))

    await waitFor(() => expect(portfolioApi.getMarketComparison).toHaveBeenLastCalledWith('all', '1M'))
    expect(await screen.findByRole('button', { name: 'S&P 500 비교' })).toHaveAttribute('aria-pressed', 'true')
    expect(await screen.findByText(/같은 날짜에 같은 돈을/)).toBeInTheDocument()
  })

  it('수익 흐름이 빈 계좌로 바꾸면 비교 단추가 없고 그 계좌의 시장 비교를 묻지 않는다', async () => {
    const user = userEvent.setup()
    vi.mocked(portfolioApi.getProfitFlow).mockImplementation(
      async (accountId: number | 'all') => ({ data: accountId === 3 ? EMPTY : FLOW }) as never
    )
    renderPage()
    await user.click(await screen.findByRole('button', { name: 'S&P 500 비교' }))
    await screen.findByText(/같은 날짜에 같은 돈을/)

    await user.selectOptions(screen.getByLabelText('계좌'), '연습')

    expect(await screen.findByText('아직 수익 흐름이 없습니다')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'S&P 500 비교' })).toBeNull()
    expect(portfolioApi.getMarketComparison).not.toHaveBeenCalledWith(3, 'ALL')
  })

  it('수익 흐름 점은 있는데 시장 비교 점이 비면 시세를 불러오지 못했다는 한 줄을 보인다', async () => {
    const user = userEvent.setup()
    vi.mocked(portfolioApi.getMarketComparison).mockResolvedValue({
      data: { symbol: 'SPY', points: [], currentProfitKrw: 0 },
    } as never)
    renderPage()

    await user.click(await screen.findByRole('button', { name: 'S&P 500 비교' }))

    expect(await screen.findByText('S&P 500 시세를 불러오지 못했습니다')).toBeInTheDocument()
    expect(readCharts()[0].lines).toEqual(['profitKrw:수익'])
  })

  it('시장 비교를 못 받으면 그래프 아래에 오류와 다시 시도를 보이고 그래프는 그대로다', async () => {
    const user = userEvent.setup()
    vi.mocked(portfolioApi.getMarketComparison).mockRejectedValueOnce(new Error('502'))
    renderPage()

    await user.click(await screen.findByRole('button', { name: 'S&P 500 비교' }))

    expect(await screen.findByText(/S&P 500 비교를 불러오지 못했습니다/)).toBeInTheDocument()
    expect(screen.getByTestId('line-chart')).toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: '다시 시도' }))

    expect(await screen.findByText(/같은 날짜에 같은 돈을/)).toBeInTheDocument()
    expect(portfolioApi.getMarketComparison).toHaveBeenCalledTimes(2)
  })

  it('자세히 펼치기 열림은 탭마다 따로 기억해 탭을 바꿨다 돌아와도, 기간을 바꿔도 그대로다', async () => {
    const user = userEvent.setup()
    renderPage()

    await user.click(await screen.findByRole('button', { name: /자세히 펼치기/ }))
    expect(screen.getByRole('button', { name: /자세히 펼치기/ })).toHaveAttribute('aria-expanded', 'true')

    await user.click(screen.getByRole('tab', { name: '종목' }))
    expect(await screen.findByRole('button', { name: /자세히 펼치기/ })).toHaveAttribute('aria-expanded', 'false')

    await user.click(screen.getByRole('tab', { name: '수익' }))
    expect(await screen.findByRole('button', { name: /자세히 펼치기/ })).toHaveAttribute('aria-expanded', 'true')

    await user.click(screen.getByRole('button', { name: '1달' }))
    await waitFor(() => expect(portfolioApi.getProfitDetail).toHaveBeenLastCalledWith('all', '1M'))
    expect(await screen.findByRole('button', { name: /자세히 펼치기/ })).toHaveAttribute('aria-expanded', 'true')
    expect(screen.getByRole('table', { name: '들고 있는 종목' })).toBeInTheDocument()

    await user.click(screen.getByRole('tab', { name: '종목' }))
    expect(await screen.findByRole('button', { name: /자세히 펼치기/ })).toHaveAttribute('aria-expanded', 'false')
  })

  it('계좌 관리로 돌아가는 링크가 있다', async () => {
    renderPage()

    expect(await screen.findByRole('link', { name: '계좌 관리' })).toHaveAttribute('href', '/account')
  })
})
