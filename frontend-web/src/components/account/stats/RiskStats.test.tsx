import { describe, it, expect } from 'vitest'
import { render, screen } from '@testing-library/react'
import { RiskStats } from './RiskStats'

const stat = (label: string) => document.querySelector(`[data-stat="${label}"]`)

describe('RiskStats', () => {
  it('시간가중 수익률 · 최대 낙폭 구간 · 변동성 · 샤프를 보인다', () => {
    render(
      <RiskStats
        risk={{
          timeWeightedReturnPercent: 12.4,
          mdd: -18.75,
          mddPeakDate: '2024-07-10',
          mddTroughDate: '2024-08-05',
          mddRecoveryDate: null,
          volatility: 21.3,
          sharpe: 0.71,
        }}
      />,
    )

    expect(stat('시간가중 수익률')).toHaveTextContent('+12.40%')
    expect(stat('최대 낙폭')).toHaveTextContent('-18.75%2024-07-10 → 2024-08-05 · 회복 전')
    expect(stat('변동성(연)')).toHaveTextContent('21.30%')
    expect(stat('샤프 비율')).toHaveTextContent('0.71')
  })

  it('달러 기준 수익률임을 이름 줄에 적는다', () => {
    render(<RiskStats risk={null} />)

    expect(screen.getByText('달러 기준 · 추가 매수를 뺀 시간가중 수익률 · 백테스트와 같은 정의')).toBeInTheDocument()
  })

  it('수익 흐름을 받지 못했으면 거래일이 모자라다고 하지 않는다', () => {
    render(<RiskStats risk={undefined} />)

    expect(screen.getByText('수익 흐름을 아직 받지 못했습니다')).toBeInTheDocument()
    expect(screen.queryByText('거래일 30일부터 보입니다')).toBeNull()
  })

  it('지표가 없으면 30일부터 보인다는 안내를 보인다', () => {
    render(<RiskStats risk={null} />)

    expect(screen.getByText('거래일 30일부터 보입니다')).toBeInTheDocument()
  })
})
