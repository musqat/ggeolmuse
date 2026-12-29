import { describe, it, expect, vi } from 'vitest'
import { render, screen } from '@testing-library/react'
import { MemoryRouter } from 'react-router-dom'
import { AccountCard } from './AccountCard'
import type { AccountSummary } from '../../services/api'

const account: AccountSummary = {
  accountId: 1,
  accountName: '메인 계좌',
  accountNumber: '1001-2024-0001',
  commissionRate: 0.0025,
  slippageRate: 0.001,
  usdBalance: 1000,
  krwBalance: 1300000,
}

function renderCard(slippageRate: number) {
  render(
    <MemoryRouter>
      <AccountCard
        account={{ ...account, slippageRate }}
        balance={{ balanceKrw: 1300000, balanceUsd: 1000 }}
        formatBalance={(amount, currency) => `${currency} ${amount}`}
        onDeposit={vi.fn()}
        onExchange={vi.fn()}
        onDelete={vi.fn()}
      />
    </MemoryRouter>
  )
}

describe('AccountCard', () => {
  it('슬리피지율을 퍼센트로 보여준다', () => {
    renderCard(0.001)

    expect(screen.getByText('슬리피지')).toBeInTheDocument()
    expect(screen.getByText('0.10%')).toBeInTheDocument()
  })

  it('넣은 요율을 소수 넷째 자리까지 그대로 보여준다', () => {
    renderCard(0.00015)

    expect(screen.getByText('0.015%')).toBeInTheDocument()
  })

  it('슬리피지율이 0 이면 0.00% 로 보여준다', () => {
    renderCard(0)

    expect(screen.getByText('0.00%')).toBeInTheDocument()
  })
})
