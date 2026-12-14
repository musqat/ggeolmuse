import { describe, it, expect, vi } from 'vitest'
import { render, screen } from '@testing-library/react'
import { DrawdownChart } from './DrawdownChart'
import { readCharts, readTooltips } from '../../../test/readCharts'

vi.mock('recharts', () => import('../../../test/rechartsProbe'))

const values = [
  { date: '2024-01-02', valueUsd: 100, valueKrw: 130000, drawdownUsd: 0, drawdownKrw: 0 },
  { date: '2024-01-03', valueUsd: 80, valueKrw: 100000, drawdownUsd: -20, drawdownKrw: -23.08 },
  { date: '2024-01-04', valueUsd: 90, valueKrw: 120000, drawdownUsd: -10, drawdownKrw: null },
  { date: '2024-01-05', valueUsd: 110, valueKrw: 140000, drawdownUsd: 0, drawdownKrw: 0 },
]
const metrics = { mdd: -23.08, mddPeakDate: '2024-01-02', mddTroughDate: '2024-01-03', mddRecoveryDate: '2024-01-05' }

describe('DrawdownChart', () => {
  it('고른 통화의 날마다 고점 대비 낙폭을 그리고 값이 없는 날은 뺀다', () => {
    render(<DrawdownChart dailyValues={values} currency="KRW" metrics={metrics} />)

    const [chart] = readCharts()
    expect(chart.points).toEqual([
      { date: '2024-01-02', drawdown: 0 },
      { date: '2024-01-03', drawdown: -23.08 },
      { date: '2024-01-05', drawdown: 0 },
    ])
    expect(chart.lines).toEqual(['drawdown:고점 대비 낙폭'])
    expect(readTooltips()[0]).toEqual(['+1234567.89%', '고점 대비 낙폭'])
  })

  it('최대 낙폭 구간을 칠하고 고점 · 저점 · 회복일을 글로 보인다', () => {
    render(<DrawdownChart dailyValues={values} currency="KRW" metrics={metrics} />)

    expect(screen.getByTestId('ref-area').dataset.area).toBe(JSON.stringify({ x1: '2024-01-02', x2: '2024-01-03' }))
    expect(screen.getByText(/최대 낙폭 -23\.08%/)).toHaveTextContent('2024-01-02 고점 → 2024-01-03 저점 · 2024-01-05 회복')
  })

  it('아직 회복 전이면 회복 전이라고 적고, 점이 둘보다 적으면 안내만 보인다', () => {
    const { unmount } = render(
      <DrawdownChart dailyValues={values} currency="USD" metrics={{ ...metrics, mddRecoveryDate: null }} />,
    )
    expect(screen.getByText(/최대 낙폭/)).toHaveTextContent('아직 회복 전')
    unmount()

    render(<DrawdownChart dailyValues={values.slice(0, 1)} currency="USD" metrics={metrics} />)
    expect(screen.getByText('이 결과에는 일별 낙폭이 없습니다')).toBeInTheDocument()
  })
})
