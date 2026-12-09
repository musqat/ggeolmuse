import { describe, it, expect, vi } from 'vitest'
import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import StockCard from './StockCard'

const card = { price: 354.05, change_1y: 18.24, low_52w: 241, high_52w: 362.5, dividend_yield: 0.43 }

describe('StockCard', () => {
  it('현재가 · 1년 변화 · 52주 범위 · 배당 수익률을 한 줄로 보인다', () => {
    render(<StockCard card={card} onStrategy={vi.fn()} />)

    expect(screen.getByText('현재가 $354.05 · 1년 +18.2% · 52주 $241.00 ~ $362.50 · 배당 수익률 0.4%')).toBeInTheDocument()
  })

  it('떨어졌으면 부호를 붙이고, 구하지 못한 칸은 줄에서 뺀다', () => {
    render(<StockCard card={{ price: 10, change_1y: -5.04, low_52w: null, high_52w: null, dividend_yield: null }} onStrategy={vi.fn()} />)

    expect(screen.getByText('현재가 $10.00 · 1년 -5.0%')).toBeInTheDocument()
  })

  it('이 종목으로 전략 돌려 보기를 누르면 알린다', async () => {
    const onStrategy = vi.fn()
    render(<StockCard card={card} onStrategy={onStrategy} />)

    await userEvent.click(screen.getByRole('button', { name: '이 종목으로 전략 돌려 보기' }))

    expect(onStrategy).toHaveBeenCalledTimes(1)
  })
})
