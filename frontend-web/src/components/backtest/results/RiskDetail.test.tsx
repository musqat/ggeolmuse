import { describe, it, expect } from 'vitest'
import { render, screen } from '@testing-library/react'
import { RiskDetail } from './RiskDetail'

const row = (label: string) => screen.getByText(label).parentElement

describe('RiskDetail', () => {
  it('소르티노 · 칼마 · 가장 긴 낙폭 기간 · 가장 나빴던 달과 해를 보인다', () => {
    render(
      <RiskDetail
        metrics={{
          volatility: 20,
          sharpe: 0.5,
          sortino: 0.91,
          calmar: 0.44,
          longestDrawdownDays: 173,
          worstMonth: { period: '2020-03', returnPercent: -12.34 },
          worstYear: { period: '2022', returnPercent: -18.5 },
        }}
        other={null}
        otherLabel="달러"
      />,
    )

    expect(row('소르티노 비율')).toHaveTextContent('0.91')
    expect(row('칼마 비율')).toHaveTextContent('0.44')
    expect(row('가장 긴 낙폭 기간')).toHaveTextContent('173일')
    expect(row('가장 나빴던 달')).toHaveTextContent('2020-03 -12.34%')
    expect(row('가장 나빴던 해')).toHaveTextContent('2022 -18.50%')
  })

  it('값이 없으면 빈 표시를 보인다', () => {
    render(<RiskDetail metrics={{}} other={null} otherLabel="달러" />)

    expect(row('소르티노 비율')).toHaveTextContent('-')
    expect(row('가장 긴 낙폭 기간')).toHaveTextContent('-')
    expect(row('가장 나빴던 달')).toHaveTextContent('-')
  })

  it('롤링 창마다 최저 · 가운데 · 최고와 수익 난 창 비율을 보인다', () => {
    render(
      <RiskDetail
        metrics={{
          rollingReturns: [{ years: 3, windows: 512, worst: -8.12, median: 11.4, best: 27.95, positivePercent: 88.28 }],
        }}
        other={null}
        otherLabel="달러"
      />,
    )

    expect(row('3년 롤링(연)')).toHaveTextContent('-8.12% · 11.40% · 27.95%')
    expect(screen.getByText(/창 512개 가운데 88.28% 수익/)).toBeInTheDocument()
  })
})
