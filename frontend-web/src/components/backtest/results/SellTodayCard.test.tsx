import { afterEach, beforeEach, describe, it, expect, vi } from 'vitest'
import { render, screen } from '@testing-library/react'
import { SellTodayCard } from './SellTodayCard'
import { sellToday } from '../../../test/sellToday'

const metrics = { cagr: 12, mdd: -28.1, mddPeakDate: '2020-02-19', mddTroughDate: '2020-03-23', mddRecoveryDate: '2020-08-10' }
const props = { sellToday, metrics, start: '2020-01-02', end: '2025-01-03' }
const cell = (label: string) => screen.getByText(label).nextElementSibling as HTMLElement

beforeEach(() => {
  vi.useFakeTimers({ toFake: ['Date'] })
  vi.setSystemTime(new Date(2025, 0, 5, 12))
})
afterEach(() => vi.useRealTimers())

describe('SellTodayCard', () => {
  it('손에 쥐는 돈을 크게, 넣은 돈 · 기간 · 세후 수익률을 한 줄로 보인다', () => {
    render(<SellTodayCard {...props} />)

    expect(screen.getByRole('heading', { name: '오늘 다 팔면 손에 쥐는 돈' })).toBeInTheDocument()
    expect(screen.getByText('₩16,900,000')).toHaveClass('text-3xl')
    expect(screen.getByText(/넣고/)).toHaveTextContent('1,000만원 넣고 5년 · 세금 뗀 뒤 +69.00%')
    expect(screen.getByTestId('backtest-return-rate')).toHaveTextContent(/^\+69\.00%$/)
    expect(screen.getByTestId('backtest-return-rate')).toHaveClass('text-gain')
  })

  it('연평균 · 최대 낙폭 · 지수 대비 세 칸을 보인다', () => {
    render(<SellTodayCard {...props} />)

    expect(cell('연평균')).toHaveTextContent('+11.07%세금 뗀 뒤')
    expect(cell('최대 낙폭')).toHaveTextContent('-28.10%2020-08-10 회복')
    expect(cell('지수 대비')).toHaveTextContent('연 +2.47%pS&P 500 연 +8.60%')
    expect(screen.getByText('-28.10%')).toHaveClass('text-loss')
    expect(screen.getByText('연 +2.47%p')).toHaveClass('text-gain')
  })

  it('지난 날을 끝으로 골랐으면 오늘 대신 그 평가일을 적는다', () => {
    render(<SellTodayCard {...props} end="2024-06-28" chosenEnd="2024-06-30" />)

    expect(screen.getByRole('heading')).toHaveTextContent('2024-06-28에 다 팔면 손에 쥐는 돈')
  })

  it('오늘을 끝으로 골라 평가일이 앞 거래일이면 오늘로 적는다', () => {
    render(<SellTodayCard {...props} chosenEnd="2025-01-05" />)

    expect(screen.getByRole('heading')).toHaveTextContent('오늘 다 팔면 손에 쥐는 돈')
  })

  it('1년 미만이면 연평균을 비우고 지수 대비는 같은 기간 차로 적는다', () => {
    const short = { ...sellToday, cagr: null, returnPercent: 4, index: { ...sellToday.index!, cagr: null, returnPercent: 6.5 } }
    render(<SellTodayCard {...props} sellToday={short} />)

    expect(cell('연평균')).toHaveTextContent('-1년 미만이면 내지 않음')
    expect(cell('지수 대비')).toHaveTextContent('-2.50%pS&P 500 같은 기간 +6.50%')
  })

  it('양도세 계산을 껐으면 세금을 뗐다고 적지 않는다', () => {
    render(<SellTodayCard {...props} sellToday={{ ...sellToday, capitalGainsTax: null }} />)

    expect(screen.getByText(/넣고/)).toHaveTextContent('양도세 계산 끔 +69.00%')
    expect(screen.queryByText('세금 뗀 뒤')).toBeNull()
  })

  it('지수 시세가 없으면 이유를, 낙폭이 회복 전이면 그렇게 적는다', () => {
    render(<SellTodayCard {...props} sellToday={{ ...sellToday, index: null }} metrics={{ ...metrics, mddRecoveryDate: null }} />)

    expect(cell('지수 대비')).toHaveTextContent('-지수 시세를 받지 못해 견주지 않음')
    expect(cell('최대 낙폭')).toHaveTextContent('아직 회복 전')
  })

  it('일별 시세가 없으면 낙폭 이유를, 떨어진 적이 없으면 하락 없음을 적는다', () => {
    const { rerender } = render(<SellTodayCard {...props} metrics={{ mdd: null }} />)
    expect(cell('최대 낙폭')).toHaveTextContent('-산 날이나 일별 시세가 없어 내지 않음')

    rerender(<SellTodayCard {...props} metrics={{ mdd: 0 }} />)
    expect(cell('최대 낙폭')).toHaveTextContent('0.00%기간 중 하락 없음')
  })

  it('산 것이 없으면 안내 한 줄만 둔다', () => {
    render(<SellTodayCard {...props} sellToday={null} />)

    expect(screen.getByText('산 것이 없어 손에 쥐는 돈을 내지 않음')).toBeInTheDocument()
    expect(screen.queryByText('지수 대비')).toBeNull()
  })
})
