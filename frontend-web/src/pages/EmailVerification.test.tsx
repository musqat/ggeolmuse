import { describe, it, expect, vi, beforeEach } from 'vitest'
import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter, Route, Routes } from 'react-router-dom'
import { AxiosError, AxiosHeaders } from 'axios'
import { authApi } from '../services/api'
import EmailVerification from './EmailVerification'

const openLogin = vi.fn()
let isAuthenticated = false
vi.mock('../services/api', () => ({ authApi: { verifyEmail: vi.fn() } }))
vi.mock('../hooks/useAuth', () => ({ useAuth: () => ({ isAuthenticated }) }))
vi.mock('../hooks/useAuthModal', () => ({ useAuthModal: () => ({ openLogin, openSignup: vi.fn() }) }))

const verifyEmail = vi.mocked(authApi.verifyEmail)

function renderPage(path = '/verify-email?token=t1') {
  return render(
    <MemoryRouter initialEntries={[path]}>
      <Routes>
        <Route path="/verify-email" element={<EmailVerification />} />
        <Route path="/" element={<p>홈</p>} />
      </Routes>
    </MemoryRouter>
  )
}

beforeEach(() => {
  vi.clearAllMocks()
  isAuthenticated = false
})

describe('EmailVerification', () => {
  it('링크의 토큰으로 한 번 인증하고 완료를 보인 뒤 로그인 창을 연다', async () => {
    // eslint-disable-next-line @typescript-eslint/no-explicit-any
    verifyEmail.mockResolvedValue({ data: undefined } as any)
    renderPage()

    expect(await screen.findByRole('heading', { name: '이메일 인증이 끝났습니다' })).toBeInTheDocument()
    expect(verifyEmail).toHaveBeenCalledOnce()
    expect(verifyEmail).toHaveBeenCalledWith('t1')
    await userEvent.click(screen.getByRole('button', { name: '로그인' }))
    expect(openLogin).toHaveBeenCalled()
  })

  it('토큰이 틀리면 서버 문구로 실패를 보인다', async () => {
    const config = { headers: new AxiosHeaders() }
    verifyEmail.mockRejectedValue(new AxiosError('x', 'ERR_BAD_REQUEST', config, null, {
      status: 400, statusText: '', headers: {}, config, data: { detail: '유효하지 않은 인증 토큰입니다' },
    }))
    renderPage()

    expect(await screen.findByRole('heading', { name: '인증하지 못했습니다' })).toBeInTheDocument()
    expect(screen.getByText('유효하지 않은 인증 토큰입니다')).toBeInTheDocument()
    expect(screen.getByText('이미 인증했다면 바로 로그인할 수 있습니다.')).toBeInTheDocument()
    await userEvent.click(screen.getByRole('button', { name: '로그인' }))
    expect(openLogin).toHaveBeenCalled()
  })

  it.each([
    ['인증이 끝난', () => verifyEmail.mockResolvedValue({ data: undefined } as never)],
    ['이미 쓴 토큰인', () => verifyEmail.mockRejectedValue(new Error('400'))],
  ])('%s 화면에서 로그인하면 홈으로 간다', async (_, arrange) => {
    isAuthenticated = true
    arrange()
    renderPage()

    expect(await screen.findByText('홈')).toBeInTheDocument()
    expect(verifyEmail).toHaveBeenCalledOnce()
  })

  it('토큰이 없으면 홈으로 보낸다', async () => {
    renderPage('/verify-email')

    expect(await screen.findByText('홈')).toBeInTheDocument()
    expect(verifyEmail).not.toHaveBeenCalled()
  })
})
