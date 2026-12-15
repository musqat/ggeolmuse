import { describe, it, expect } from 'vitest'
import { render, screen } from '@testing-library/react'
import { BenchmarkCard } from './BenchmarkCard'

const cell = (label: string) => screen.getByText(label).parentElement

describe('BenchmarkCard', () => {
  it('보유 수익률 · 연평균 · 초과 연수익 · 시장 노출을 보인다', () => {
    render(
      <BenchmarkCard
        benchmark={{ totalReturnPercent: 84.2, cagr: 13.05, mdd: -33.92, excessCagr: -2.41, exposurePercent: 63.5 }}
      />,
    )

    expect(cell('보유 수익률')).toHaveTextContent('+84.20%')
    expect(cell('보유 수익률')).toHaveTextContent('최대 낙폭 -33.92%')
    expect(cell('보유 연평균')).toHaveTextContent('13.05%')
    expect(cell('초과 연수익')).toHaveTextContent('-2.41%')
    expect(cell('시장 노출')).toHaveTextContent('63.50%')
  })

  it('1년이 안 돼 연평균이 없으면 빈 표시를 보인다', () => {
    render(
      <BenchmarkCard benchmark={{ totalReturnPercent: 5, cagr: null, mdd: null, excessCagr: null, exposurePercent: 100 }} />,
    )

    expect(cell('보유 연평균')).toHaveTextContent('-')
    expect(cell('초과 연수익')).toHaveTextContent('-')
  })
})
