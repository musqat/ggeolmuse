import { describe, it, expect } from 'vitest'
import { render, screen, within } from '@testing-library/react'
import { MonthlyReturnsTable } from './MonthlyReturnsTable'

const months = [
  { period: '2024-11', returnPercent: 10 },
  { period: '2024-12', returnPercent: -10 },
  { period: '2025-01', returnPercent: 5 },
]

describe('MonthlyReturnsTable', () => {
  it('해마다 한 줄, 1 ~ 12월 칸에 수익률을 넣고 없는 달은 빈 표시, 끝 칸은 그 해 달 수익률을 곱한 값', () => {
    render(<MonthlyReturnsTable returns={months} />)

    const rows = screen.getAllByRole('row').slice(1)
    expect(rows.map((row) => within(row).getAllByRole('cell')[0].textContent)).toEqual(['2024', '2025'])
    const cells2024 = within(rows[0]).getAllByRole('cell').map((cell) => cell.textContent)
    expect(cells2024[1]).toBe('-')
    expect(cells2024[11]).toBe('+10.00%')
    expect(cells2024[12]).toBe('-10.00%')
    expect(cells2024[13]).toBe('-1.00%')
    expect(within(rows[1]).getAllByRole('cell')[13].textContent).toBe('+5.00%')
  })

  it('달 수익률이 없으면 안내만 보인다', () => {
    render(<MonthlyReturnsTable returns={[]} />)

    expect(screen.getByText('달마다 수익률을 낼 날이 없습니다')).toBeInTheDocument()
  })
})
