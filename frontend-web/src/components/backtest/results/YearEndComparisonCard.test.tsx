import { describe, it, expect } from 'vitest'
import { render, screen } from '@testing-library/react'
import { YearEndComparisonCard } from './YearEndComparisonCard'
import { sellToday } from '../../../test/sellToday'

const yearEnd = sellToday.yearEnd!
const row = (name: RegExp) => screen.getByRole('row', { name })

describe('YearEndComparisonCard', () => {
  it('안 채움 · 채움 줄에 세금 + 비용과 손에 쥐는 돈을, 제목 옆에 더 남는 돈을 보이고 지금 결과 줄을 가린다', () => {
    render(<YearEndComparisonCard sellToday={sellToday} />)

    expect(row(/^안 채움/)).toHaveTextContent('안 채움지금 결과₩918,000₩16,900,000')
    expect(row(/^채움/)).toHaveTextContent('채움₩118,000₩17,700,000')
    expect(screen.getByText('80만원 더 남음')).toHaveClass('text-gain')
  })

  it('공제를 채운 실행이면 채움 줄이 지금 결과', () => {
    render(<YearEndComparisonCard sellToday={{ ...sellToday, amountKrw: 17700000 }} />)

    expect(row(/^채움/)).toHaveTextContent('지금 결과')
    expect(row(/^안 채움/)).not.toHaveTextContent('지금 결과')
  })

  it('덜 남거나 같으면 그렇게 적는다', () => {
    const compared = (amountKrw: number) => ({
      ...sellToday,
      yearEnd: { ...yearEnd, with: { ...yearEnd.with, amountKrw }, gainKrw: amountKrw - 16900000 },
    })
    const { rerender } = render(<YearEndComparisonCard sellToday={compared(16870000)} />)
    expect(screen.getByText('3만원 덜 남음')).toHaveClass('text-loss')

    rerender(<YearEndComparisonCard sellToday={compared(16900000)} />)
    expect(screen.getByText('차이 없음')).toBeInTheDocument()
    expect(screen.queryByText('지금 결과')).toBeNull()
  })

  it('2년이 안 되면 안내 한 줄, 양도세를 끄거나 산 것이 없으면 아무것도 두지 않는다', () => {
    const { container, rerender } = render(<YearEndComparisonCard sellToday={{ ...sellToday, yearEnd: null }} />)
    expect(container).toHaveTextContent('연말마다 250만원 공제 채우기: 2년 이상이면 비교할 수 있음')

    rerender(<YearEndComparisonCard sellToday={{ ...sellToday, yearEnd: null, capitalGainsTax: null }} />)
    expect(container).toBeEmptyDOMElement()
    rerender(<YearEndComparisonCard sellToday={null} />)
    expect(container).toBeEmptyDOMElement()
  })
})
