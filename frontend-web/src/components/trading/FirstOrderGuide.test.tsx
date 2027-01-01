import { describe, it, expect } from 'vitest'
import { render, screen } from '@testing-library/react'
import { MemoryRouter } from 'react-router-dom'
import FirstOrderGuide from './FirstOrderGuide'

const renderGuide = (krwBalance: number, usdBalance = 0) =>
  render(
    <MemoryRouter>
      <FirstOrderGuide accounts={[{ accountId: 1, accountName: '기본 계좌', krwBalance, usdBalance }]} selectedAccountId={1} orderType="buy" />
    </MemoryRouter>
  )

describe('FirstOrderGuide', () => {
  it('원화가 있는 계좌면 환전만 안내한다', () => {
    renderGuide(1_000_000)

    expect(screen.getByText('달러가 없어 매수할 수 없습니다. 원화를 달러로 환전하세요.')).toBeInTheDocument()
    expect(screen.getByRole('link', { name: '환전하러 가기' })).toHaveAttribute('href', '/account')
  })

  it('원화도 없는 계좌면 입금부터 안내한다', () => {
    renderGuide(0)

    expect(screen.getByText('달러가 없어 매수할 수 없습니다. 원화를 입금하고 달러로 환전하세요.')).toBeInTheDocument()
    expect(screen.getByRole('link', { name: '입금 · 환전하러 가기' })).toBeInTheDocument()
  })

  it('달러가 있으면 안내가 없다', () => {
    renderGuide(0, 10)

    expect(screen.queryByRole('note')).toBeNull()
  })
})
