import { describe, it, expect, vi, beforeEach } from 'vitest'
import { render, screen, within } from '@testing-library/react'
import { chatAdminApi } from '@services/adminApi'
import ChatWishesSection from './ChatWishesSection'

vi.mock('@services/adminApi', () => ({ chatAdminApi: { getWishes: vi.fn() } }))

beforeEach(() => vi.clearAllMocks())

describe('ChatWishesSection', () => {
  it('최근 90일 원한 전략을 많이 원한 순으로 보인다', async () => {
    vi.mocked(chatAdminApi.getWishes).mockResolvedValue({
      days: 90, wishes: [{ summary: '하락 때 추가 매수', count: 5 }, { summary: '매달 적립식', count: 3 }],
    })
    render(<ChatWishesSection />)

    const rows = await screen.findAllByRole('row')
    expect(rows.slice(1).map((row) => within(row).getAllByRole('cell').map((cell) => cell.textContent))).toEqual([
      ['1', '하락 때 추가 매수', '5'],
      ['2', '매달 적립식', '3'],
    ])
    expect(screen.getByText('최근 90일 AI 백테스트 추천 요청의 전략 모양(종목 · 금액 · 날짜 · 사용자 정보 없음)')).toBeInTheDocument()
  })

  it('요청이 없으면 없다고 보인다', async () => {
    vi.mocked(chatAdminApi.getWishes).mockResolvedValue({ days: 90, wishes: [] })
    render(<ChatWishesSection />)

    expect(await screen.findByText('최근 90일 추천 요청이 없습니다')).toBeInTheDocument()
  })

  it('못 불러오면 문구를 보인다', async () => {
    vi.mocked(chatAdminApi.getWishes).mockRejectedValue(new Error('down'))
    render(<ChatWishesSection />)

    expect(await screen.findByText('원한 전략을 불러오지 못했습니다.')).toBeInTheDocument()
  })
})
