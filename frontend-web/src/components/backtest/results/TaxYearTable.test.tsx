import { describe, it, expect } from 'vitest'
import { render, screen, within } from '@testing-library/react'
import { TaxYearTable } from './TaxYearTable'

const years = [
  { year: 2023, realizedGainKrw: -500000, deductionKrw: 0, taxKrw: 0, dueDate: '2024-05-01', paidKrw: 0 },
  { year: 2024, realizedGainKrw: 4000000, deductionKrw: 2500000, taxKrw: 330000, dueDate: '2025-05-01', paidKrw: 330000 },
  { year: 2025, realizedGainKrw: 3000000, deductionKrw: 2500000, taxKrw: 110000, dueDate: null, paidKrw: 0 },
]
const cells = (name: RegExp) => within(screen.getByRole('row', { name })).getAllByRole('cell').map((cell) => cell.textContent)

describe('TaxYearTable', () => {
  it('실현 이익 · 공제 · 양도세 · 납부일 · 낸 금액이고 납부일이 기간 뒤인 해는 기간 뒤, 세금이 0 인 해는 납부일을 - 로 보인다', () => {
    render(<TaxYearTable years={years} />)

    expect(screen.getAllByRole('columnheader').map((header) => header.textContent)).toEqual([
      '연도',
      '실현 이익',
      '공제',
      '양도세',
      '납부일',
      '낸 금액',
    ])
    expect(cells(/2023년/)).toEqual(['-₩500,000', '₩0', '₩0', '-', '₩0'])
    expect(cells(/2024년/)).toEqual(['+₩4,000,000', '₩2,500,000', '₩330,000', '2025-05-01', '₩330,000'])
    expect(cells(/2025년/)).toEqual(['+₩3,000,000', '₩2,500,000', '₩110,000', '기간 뒤', '₩0'])
  })

  it('납부일이 기간 안인데 다 내지 못한 해는 낸 금액 아래에 남은 세금을 보인다', () => {
    render(
      <TaxYearTable
        years={[
          { ...years[1], paidKrw: 220000 },
          { ...years[2], dueDate: '2026-05-01' },
        ]}
      />,
    )

    expect(cells(/2024년/)).toEqual(['+₩4,000,000', '₩2,500,000', '₩330,000', '2025-05-01', '₩220,000₩110,000 남음'])
    expect(cells(/2025년/)).toEqual(['+₩3,000,000', '₩2,500,000', '₩110,000', '2026-05-01', '₩0₩110,000 남음'])
  })

  it('판 거래가 없으면 표 대신 양도세 없음 안내를 보인다', () => {
    render(<TaxYearTable years={[]} />)

    expect(screen.getByText('판 거래가 없어 양도세 없음')).toBeInTheDocument()
    expect(screen.queryByRole('table')).toBeNull()
  })

  it('칸 안에서만 가로 스크롤한다', () => {
    render(<TaxYearTable years={years} />)

    expect(screen.getByRole('table').parentElement).toHaveClass('overflow-x-auto')
  })
})
