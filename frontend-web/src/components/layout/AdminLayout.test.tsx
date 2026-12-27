import { describe, it, expect, vi } from 'vitest'
import { render, screen } from '@testing-library/react'
import { MemoryRouter } from 'react-router-dom'
import { useAuth } from '../../hooks/useAuth'
import AdminLayout from './AdminLayout'

vi.mock('../../hooks/useAuth', () => ({ useAuth: vi.fn() }))

describe('AdminLayout', () => {
  it('관리자 이름 앞을 띄어 쓴다', () => {
    vi.mocked(useAuth).mockReturnValue({ user: { nickname: '운영자' }, logout: vi.fn() } as never)
    render(
      <MemoryRouter>
        <AdminLayout />
      </MemoryRouter>
    )

    expect(screen.getByText('관리자:').parentElement?.textContent).toBe('관리자: 운영자')
  })

  it('본문 자리(main)는 앱이 감싸므로 따로 두지 않는다', () => {
    vi.mocked(useAuth).mockReturnValue({ user: { nickname: '운영자' }, logout: vi.fn() } as never)
    render(
      <MemoryRouter>
        <AdminLayout />
      </MemoryRouter>
    )

    expect(screen.queryByRole('main')).toBeNull()
  })

  it('시장 데이터 · 사용자 · 통계 탭으로 간다', () => {
    vi.mocked(useAuth).mockReturnValue({ user: { nickname: '운영자' }, logout: vi.fn() } as never)
    render(
      <MemoryRouter>
        <AdminLayout />
      </MemoryRouter>
    )

    expect(screen.getByRole('link', { name: '통계' })).toHaveAttribute('href', '/admin/stats')
    expect(screen.getByRole('link', { name: '사용자 관리' })).toHaveAttribute('href', '/admin/users')
  })
})
