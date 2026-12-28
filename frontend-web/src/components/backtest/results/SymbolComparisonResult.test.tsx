import { describe, it, expect, vi } from 'vitest'
import { render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { SymbolComparisonResult } from './SymbolComparisonResult'
import { CompareSymbolsChartMemoized } from './CompareSymbolsChartMemoized'
import { readCharts } from '../../../test/readCharts'

vi.mock('recharts', () => import('../../../test/rechartsProbe'))
vi.mock('./CompareSymbolsChartMemoized', () => ({ CompareSymbolsChartMemoized: vi.fn(() => null) }))

const metrics = (cagr: number, mdd: number) => ({
  cagr,
  mdd,
  mddPeakDate: '2023-07-31',
  mddTroughDate: '2023-10-27',
  mddRecoveryDate: null,
  volatility: 20,
  sharpe: 0.5,
})

// 서버 모양: 표에 쓰는 칸은 위, 상세 · 일별 값 · 지표는 additionalData
const item = (symbol: string, totalReturnPercent: number, cagr: number, mdd: number, endValue: number) => ({
  code: symbol,
  name: symbol,
  totalReturnPercent,
  totalReturnKrw: endValue - 1000000,
  currentValueKrw: endValue - 10000,
  fxReturnPercent: 3.85,
  optimalBuyDate: '2023-03-01',
  optimalBuyPrice: 95,
  optimalSellDate: '2023-12-01',
  optimalSellPrice: 130,
  additionalData: {
    purchaseDate: '2023-01-03',
    currentDate: '2024-01-03',
    investmentAmount: 1000000,
    totalAssetKrw: endValue,
    shares: 10,
    purchasePrice: 100,
    currentPrice: 110,
    purchaseFxRate: 1300,
    currentFxRate: 1350,
    optimalReturnPercent: 36.84,
    metricsKrw: metrics(cagr, mdd),
    metricsUsd: metrics(cagr - 2, mdd - 3),
    dailyValues: [
      { date: '2023-01-03', valueUsd: 769.23, valueKrw: 1000000 },
      { date: '2024-01-03', valueUsd: endValue / 1350, valueKrw: endValue },
    ],
  },
})

const result = {
  mode: 'compare-symbols',
  investmentAmount: 1000000,
  averageReturn: 10,
  medianReturn: 10,
  bestPerformer: { name: 'MSFT', code: 'MSFT', totalReturnPercent: 15 },
  items: [item('AAPL', 5, 5.1, -30, 1050000), item('MSFT', 15, 15.2, -12, 1150000)],
}

const renderResult = (value: object = result, purchaseDate = '2023-01-03') =>
  render(<SymbolComparisonResult result={value as never} comparePurchaseDate={purchaseDate} compareSaleDate="" />)

const row = (symbol: string) => screen.getByText(symbol, { selector: 'td span span' }).closest('tr') as HTMLElement
// 표 줄 종목 앞 색 점의 색
const dotColor = (symbol: string) => (row(symbol).querySelector('span[aria-hidden]') as HTMLElement).style.background

describe('SymbolComparisonResult', () => {
  it('배당 기록을 못 받은 종목을 모아 결과 맨 위에 한 번 알림', () => {
    const [aapl, msft] = result.items
    renderResult({
      ...result,
      items: [
        { ...aapl, additionalData: { ...aapl.additionalData, dividendUnavailableSymbols: ['AAPL'] } },
        { ...msft, additionalData: { ...msft.additionalData, dividendUnavailableSymbols: ['MSFT', 'AAPL'] } },
      ],
    })

    expect(screen.getByRole('note')).toHaveTextContent('배당 기록을 받지 못해 배당 없이 계산한 종목: AAPL · MSFT')
  })

  it('종료일 전 종가로 계산한 종목을 모아 결과 맨 위에 한 번 알림', () => {
    renderResult({
      ...result,
      items: result.items.map((item) => ({ ...item, additionalData: { ...item.additionalData, earlierPrices: [{ symbol: 'AAPL', date: '2024-06-28' }] } })),
    })

    expect(screen.getByRole('note')).toHaveTextContent(/그 전 종가로 계산한 종목: AAPL\(2024-06-28\)$/)
  })

  it('배당 기록을 다 받았으면 알림 없음', () => {
    renderResult()

    expect(screen.queryByText(/배당 없이 계산한 종목/)).toBeNull()
  })

  it('요약 한 줄에 종목 수 · 투자금 · 최고 · 평균 · 중앙값을 보인다', () => {
    renderResult()

    expect(screen.getByText(/종목 2개 · ₩1,000,000씩/)).toHaveTextContent(
      '종목 2개 · ₩1,000,000씩 · 최고 MSFT +15.00% · 평균 +10.00% · 중앙값 +10.00%',
    )
  })

  it('표는 총 수익률 순이고 종목 코드를 따로 보인다', () => {
    renderResult()

    const names = screen.getAllByText(/^(AAPL|MSFT)$/, { selector: 'td span span' }).map((el) => el.textContent)
    expect(names).toEqual(['MSFT', 'AAPL'])
    expect(screen.getByText('MSFT', { exact: true, selector: 'td span span' })).toBeVisible()
  })

  it('칸마다 가장 좋은 값에 최고, 최대 낙폭은 가장 적음을 표시한다', () => {
    renderResult()

    expect(within(row('MSFT')).getAllByText('최고')).toHaveLength(3)
    expect(within(row('MSFT')).getByText('가장 적음')).toBeInTheDocument()
    expect(within(row('AAPL')).queryByText('최고')).toBeNull()
    expect(within(row('MSFT')).getByText('23.07.31 → 23.10.27 · 회복 전')).toBeInTheDocument()
  })

  it('줄을 누르면 누른 종목 상세가 펼쳐지고 다른 종목 줄을 누르면 바뀐다', async () => {
    renderResult()

    await userEvent.click(row('AAPL'))
    expect(screen.getByText('보유일').nextElementSibling).toHaveTextContent('365일')
    expect(screen.getByText('보유 주식').nextElementSibling).toHaveTextContent('10주')
    expect(screen.getByText('주식 · 현금').nextElementSibling).toHaveTextContent('₩1,040,000 · ₩10,000')
    expect(screen.getByText('매수 환율').nextElementSibling).toHaveTextContent('₩1,300.00')
    expect(screen.getByText('최적 매수').nextElementSibling).toHaveTextContent('2023-03-01 · $95.00')
    expect(screen.getByRole('button', { name: 'AAPL 상세' })).toHaveAttribute('aria-expanded', 'true')

    await userEvent.click(row('MSFT'))
    expect(screen.getAllByText('보유일')).toHaveLength(1)
    expect(screen.getByRole('button', { name: 'AAPL 상세' })).toHaveAttribute('aria-expanded', 'false')
  })

  it('양도세를 요청했으면 세후 수익률 칸을 두고 펼치면 펼친 종목의 양도세 합 · 낸 양도세 · 남은 양도세 · 세후 총 평가를 보인다', async () => {
    const tax = (afterTaxReturnPercent: number, totalTaxKrw: number) => ({
      years: [{ year: 2024, realizedGainKrw: 3000000, deductionKrw: 2500000, taxKrw: totalTaxKrw, dueDate: null, paidKrw: 0 }],
      totalTaxKrw,
      paidTaxKrw: 0,
      unpaidTaxKrw: totalTaxKrw,
      cashKrw: 10000,
      stockKrw: 1100000,
      afterTaxValueKrw: 1000000,
      afterTaxReturnPercent,
    })
    const [aapl, msft] = result.items
    renderResult({ ...result, items: [{ ...aapl, capitalGainsTax: tax(4, 110000) }, { ...msft, capitalGainsTax: tax(13.9, 110000) }] })

    expect(screen.getByRole('columnheader', { name: '세후 수익률' })).toBeInTheDocument()
    expect(within(row('MSFT')).getAllByText('최고')).toHaveLength(4)
    expect(row('AAPL')).toHaveTextContent('+4.00%')
    await userEvent.click(row('AAPL'))
    expect(screen.getByText('양도세 합').nextElementSibling).toHaveTextContent('₩110,000')
    expect(screen.getByText('낸 양도세').nextElementSibling).toHaveTextContent('₩0')
    expect(screen.getByText('남은 양도세').nextElementSibling).toHaveTextContent('-₩110,000')
    expect(screen.getByText('세후 총 평가').nextElementSibling).toHaveTextContent('₩1,000,000')
    expect(screen.getByRole('row', { name: /^2024년/ })).toHaveTextContent('기간 뒤₩0')
  })

  it('달러 기준이면 연평균 · 최대 낙폭만 달러로 바꾸고 총 수익률은 그대로 둔다', async () => {
    renderResult()

    await userEvent.click(screen.getByRole('button', { name: '달러 기준' }))

    expect(row('MSFT')).toHaveTextContent('+15.00%')
    expect(row('MSFT')).toHaveTextContent('+13.20%')
    expect(row('MSFT')).toHaveTextContent('-15.00%')
    expect(screen.getByText(/총 수익률 · 평가 가치는 원화 기준/)).toBeInTheDocument()
  })

  it('수익률 추이는 종목마다 일별 값 ÷ 투자금을 배수로 그린다', () => {
    renderResult()

    const [chart] = readCharts()
    expect(chart.lines).toEqual(['MSFT:MSFT', 'AAPL:AAPL'])
    expect(chart.points).toEqual([
      { date: '2023-01-03', MSFT: 1, AAPL: 1 },
      { date: '2024-01-03', MSFT: 1.15, AAPL: 1.05 },
    ])
  })

  it('주가 추이 비교는 접어 두고 열 때 그린다', async () => {
    renderResult()

    expect(vi.mocked(CompareSymbolsChartMemoized)).not.toHaveBeenCalled()
    await userEvent.click(screen.getByText('주가 추이 비교'))
    expect(vi.mocked(CompareSymbolsChartMemoized)).toHaveBeenCalled()
  })

  it('일부 종목만 다른 날 샀으면 그 종목을 적어 알린다', () => {
    const items = result.items.map((each, index) =>
      index === 1 ? { ...each, additionalData: { ...each.additionalData, purchaseDate: '2023-01-05' } } : each
    )
    renderResult({ ...result, items })

    expect(
      screen.getByText(`${items[1].code}: 선택한 시작일(2023-01-03)에 시세가 없어 다음 거래일(2023-01-05) 종가로 샀습니다.`)
    ).toBeInTheDocument()
    expect(screen.queryByText(/휴장일이라/)).toBeNull()
  })

  it('계산하지 못해 빠진 종목을 이유와 함께 알린다', () => {
    renderResult({ ...result, skipped: [{ name: 'NEWCO', code: 'STOCK_DATA_NOT_FOUND' }, { name: 'GONE', code: 'DATA_NOT_FOUND', message: '데이터를 찾을 수 없습니다.' }] })

    expect(screen.getByRole('note')).toHaveTextContent('계산하지 못해 비교에서 뺀 종목')
    expect(screen.getByText('NEWCO: 고른 기간에 시세가 없음(시작일 뒤에 상장했거나 거래가 멈춤)')).toBeInTheDocument()
    expect(screen.getByText('GONE: 데이터를 찾을 수 없습니다.')).toBeInTheDocument()
  })

  it('고른 시작일이 휴장일이라 다른 날 샀으면 한 번 알린다', () => {
    renderResult(result, '2023-01-01')

    expect(screen.getAllByText(/휴장일이라/)).toHaveLength(1)
  })

  it('일별 값이 없는 응답이면 수익률 추이 자리에 안내를 보인다', () => {
    const bare = { ...result, items: result.items.map((i) => ({ ...i, additionalData: { ...i.additionalData, dailyValues: [] } })) }
    renderResult(bare)

    expect(screen.getByText('이 결과에는 일별 값이 없습니다')).toBeInTheDocument()
  })

  it('종목 10개면 9 · 10번째 색도 1 · 2번째와 다름', () => {
    const symbols = Array.from({ length: 10 }, (_, i) => `SYM${i + 1}`)
    renderResult({ ...result, bestPerformer: undefined, items: symbols.map((symbol, i) => item(symbol, i, i, -10, 1000000 + i)) })

    const colors = symbols.map(dotColor)
    expect(colors.slice(8).filter((color) => colors.slice(0, 2).includes(color))).toEqual([])
    expect(new Set(colors).size).toBe(10)
  })
})
