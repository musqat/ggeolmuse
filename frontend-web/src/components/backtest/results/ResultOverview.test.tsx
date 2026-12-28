import { describe, it, expect, vi } from 'vitest'
import { useState, type ComponentProps } from 'react'
import { render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { ResultOverview as Overview } from './ResultOverview'
import type { MetricCurrency } from './CurrencyToggle'
import { readCharts } from '../../../test/readCharts'
import { sellToday } from '../../../test/sellToday'

vi.mock('recharts', () => import('../../../test/rechartsProbe'))

const metricsKrw = {
  cagr: 14.86,
  mdd: -28.1,
  mddPeakDate: '2020-02-19',
  mddTroughDate: '2020-03-23',
  mddRecoveryDate: '2020-08-10',
  volatility: 24.5,
  sharpe: 0.62,
}

const metricsUsd = {
  cagr: 12.4,
  mdd: -33.5,
  mddPeakDate: '2020-02-19',
  mddTroughDate: '2020-03-23',
  mddRecoveryDate: null,
  volatility: 29.1,
  sharpe: 0.41,
}

const result = {
  sellToday,
  metricsKrw,
  metricsUsd,
}

// currency 상태를 가진 ResultOverview
const ResultOverview = (props: Omit<ComponentProps<typeof Overview>, 'currency' | 'onCurrencyChange' | 'deposits'> & {
  deposits?: ComponentProps<typeof Overview>['deposits']
}) => {
  const [currency, setCurrency] = useState<MetricCurrency>('KRW')
  return <Overview deposits={[]} {...props} currency={currency} onCurrencyChange={setCurrency} />
}

describe('ResultOverview', () => {
  it('손에 쥐는 돈 카드 · 연말 비교 · 넘긴 카드 · 차트 탭 차례로 둔다', () => {
    render(<ResultOverview result={result} belowCards={<p>매매 통계</p>} />)

    const shown = [
      screen.getByText('오늘 다 팔면 손에 쥐는 돈'),
      screen.getByText('연말마다 250만원 공제 채우기'),
      screen.getByText('매매 통계'),
      screen.getByRole('tablist'),
    ]
    shown.slice(1).forEach((node, i) => expect(shown[i].compareDocumentPosition(node)).toBe(Node.DOCUMENT_POSITION_FOLLOWING))
    expect(screen.getByText('차트 · 위험 지표는 세금 떼기 전')).toBeInTheDocument()
  })

  it('맨 위 카드의 낙폭은 달러 기준을 눌러도 원화 그대로다', async () => {
    render(<ResultOverview result={result} />)
    await userEvent.click(screen.getByRole('button', { name: '달러 기준' }))

    expect(screen.getByRole('button', { name: '달러 기준' })).toHaveAttribute('aria-pressed', 'true')
    expect(screen.getByText('최대 낙폭').nextElementSibling).toHaveTextContent('-28.10%')
  })

  it('응답에 지표 칸이 없으면 지표 기준 전환을 두지 않는다', () => {
    render(<ResultOverview result={{ ...result, metricsKrw: undefined, metricsUsd: undefined }} />)

    expect(screen.queryByRole('button', { name: '달러 기준' })).toBeNull()
  })

  it('자산 추이에 고른 통화의 평가 가치 · 누적 투자금과 매수 점을 그린다', async () => {
    const dailyValues = [
      { date: '2024-01-15', valueUsd: 1000, valueKrw: 1300000 },
      { date: '2024-02-15', valueUsd: 2100, valueKrw: 2800000 },
      { date: '2024-03-15', valueUsd: 2300, valueKrw: 3000000 },
    ]
    const deposits = [
      { date: '2024-01-15', krw: 1300000, usd: 1000 },
      { date: '2024-02-15', krw: 1300000, usd: 980 },
    ]
    render(<ResultOverview result={{ ...result, dailyValues }} deposits={deposits} timeWeighted />)

    const [chart] = readCharts()
    expect(chart.points.map((p: { value: number; invested: number }) => [p.value, p.invested])).toEqual([[1300000, 1300000], [2800000, 2600000], [3000000, 2600000]])
    expect(chart.lines).toEqual(['value:평가 가치', 'invested:누적 투자금'])
    // 점은 누적 투자금 선 위의 돈을 넣어 매수한 날(판 돈으로만 산 날은 넣은 돈이 없어 점이 없음)
    expect(screen.getByText('평가 가치와 그때까지 넣은 돈, 점은 매수한 날')).toBeInTheDocument()
    expect(screen.getByText('매수')).toBeInTheDocument()
    expect(screen.queryByText('입금')).toBeNull()
    expect(chart.dots).toEqual([
      { x: '2024-01-15', y: 1300000, fill: '#8b5cf6' },
      { x: '2024-02-15', y: 2600000, fill: '#8b5cf6' },
    ])

    await userEvent.click(screen.getByRole('button', { name: '달러 기준' }))
    expect(readCharts()[0].points.map((p: { value: number; invested: number }) => [p.value, p.invested])).toEqual([[1000, 1000], [2100, 1980], [2300, 1980]])
  })

  it('차트 탭을 넘기면 자산 추이 뒤에 묶고 자산 추이를 먼저 보인다', async () => {
    const dailyValues = [
      { date: '2024-01-15', valueUsd: 1000, valueKrw: 1300000 },
      { date: '2024-02-15', valueUsd: 1100, valueKrw: 1400000 },
    ]
    render(
      <ResultOverview
        result={{ ...result, dailyValues }}

        chartTabs={[{ key: 'price', label: '주가 추이', render: () => <p>주가 차트</p> }]}
      />,
    )

    expect(screen.getByRole('tab', { name: '자산 추이' })).toHaveAttribute('aria-selected', 'true')
    expect(screen.queryByRole('heading', { name: '자산 추이' })).toBeNull()
    expect(readCharts()).toHaveLength(1)
    expect(screen.getByText('평가 가치와 그때까지 넣은 돈, 점은 매수한 날')).toBeInTheDocument()

    await userEvent.click(screen.getByRole('tab', { name: '주가 추이' }))

    expect(screen.getByText('주가 차트')).toBeVisible()
    expect(screen.getByTestId('line-chart')).not.toBeVisible()
  })

  it('자산 추이 다음에 낙폭 · 월별 수익률 탭을 두고 고른 통화 지표로 그린다', async () => {
    const dailyValues = [
      { date: '2024-01-15', valueUsd: 1000, valueKrw: 1300000, drawdownKrw: 0, drawdownUsd: 0 },
      { date: '2024-02-15', valueUsd: 900, valueKrw: 1200000, drawdownKrw: -7.69, drawdownUsd: -10 },
    ]
    render(
      <ResultOverview
        result={{
          ...result,
          dailyValues,
          metricsKrw: { mdd: -7.69, monthlyReturns: [{ period: '2024-02', returnPercent: -7.69 }] },
          metricsUsd: { mdd: -10 },
        }}

        chartTabs={[{ key: 'price', label: '주가 추이', render: () => <p>주가 차트</p> }]}
      />,
    )

    expect(screen.getAllByRole('tab').map((tab) => tab.textContent)).toEqual(['자산 추이', '낙폭', '월별 수익률', '주가 추이'])
    await userEvent.click(screen.getByRole('tab', { name: '낙폭' }))
    expect(readCharts()[1].points).toEqual([
      { date: '2024-01-15', drawdown: 0 },
      { date: '2024-02-15', drawdown: -7.69 },
    ])
    await userEvent.click(screen.getByRole('tab', { name: '월별 수익률' }))
    expect(within(screen.getByRole('tabpanel', { name: '월별 수익률' })).getByRole('table')).toHaveTextContent('-7.69%')
  })

  it('새 결과가 오면 마지막에 연 탭 대신 자산 추이 탭으로 돌아간다', async () => {
    const chartTabs = [{ key: 'price', label: '주가 추이', render: () => <p>주가 차트</p> }]
    const { rerender } = render(<ResultOverview result={result} chartTabs={chartTabs} />)
    await userEvent.click(screen.getByRole('tab', { name: '주가 추이' }))
    rerender(<ResultOverview result={result} chartTabs={chartTabs} />)

    expect(screen.getByRole('tab', { name: '주가 추이' })).toHaveAttribute('aria-selected', 'true')
    rerender(<ResultOverview result={{ ...result }} chartTabs={chartTabs} />)

    expect(screen.getByRole('tab', { name: '자산 추이' })).toHaveAttribute('aria-selected', 'true')
    expect(screen.queryByText('주가 차트')).toBeNull()
  })

  it('일별 값이 둘보다 적으면 자산 추이 자리에 안내를 보인다', () => {
    render(<ResultOverview result={result} />)

    expect(screen.getByText('이 결과에는 일별 값이 없습니다')).toBeInTheDocument()
  })
})
