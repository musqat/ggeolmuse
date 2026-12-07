import { describe, it, expect } from 'vitest'
import { render, screen } from '@testing-library/react'
import { MemoryRouter } from 'react-router-dom'
import SiteFooter from './SiteFooter'
import { closingNotice } from '../../utils/closingNotice'

describe('SiteFooter', () => {
  it('모의투자 고지 · 운영 시간과 약관 · 처리방침 링크를 보인다', () => {
    render(<MemoryRouter><SiteFooter now={new Date('2026-12-02T03:00:00Z')} /></MemoryRouter>)

    expect(screen.getByText(/실제 돈이 오가지 않는 모의투자/)).toBeInTheDocument()
    expect(screen.getByText(/평일 07:30 ~ 19:00\(KST\)/)).toBeInTheDocument()
    expect(screen.getByRole('link', { name: '이용약관' })).toHaveAttribute('href', '/terms')
    expect(screen.getByRole('link', { name: '개인정보 처리방침' })).toHaveAttribute('href', '/privacy')
    expect(screen.queryByRole('status')).not.toBeInTheDocument()
  })

  it('평일 18:30 ~ 19:00(KST) 에는 남은 분과 함께 종료 예고를 보인다', () => {
    // 2026-12-02(수) 18:45 KST
    render(<MemoryRouter><SiteFooter now={new Date('2026-12-02T09:45:00Z')} /></MemoryRouter>)

    expect(screen.getByRole('status')).toHaveTextContent('15분 뒤 19:00 에 서비스가 꺼집니다')
  })
})

describe('closingNotice', () => {
  it('평일 18:30 전 · 19:00 뒤 · 주말에는 예고가 없다', () => {
    expect(closingNotice(new Date('2026-12-02T09:29:00Z'))).toBeNull()
    expect(closingNotice(new Date('2026-12-02T10:00:00Z'))).toBeNull()
    // 2026-12-05(토) 18:45 KST
    expect(closingNotice(new Date('2026-12-05T09:45:00Z'))).toBeNull()
    expect(closingNotice(new Date('2026-12-02T09:59:30Z'))).toBe('1분 뒤 19:00 에 서비스가 꺼집니다')
  })
})
