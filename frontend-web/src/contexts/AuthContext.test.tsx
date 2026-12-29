import React from 'react'
import { describe, it, expect, vi, beforeEach } from 'vitest'
import { render, renderHook, screen, waitFor, act } from '@testing-library/react'
import { AxiosError, type AxiosResponse } from 'axios'
import { authApi, refreshAccessToken } from '../services/api'
import { useAuth } from '../hooks/useAuth'
import { QueryClient, QueryClientProvider, useQuery } from '@tanstack/react-query'
import { AuthProvider } from './AuthContext'

vi.mock('../services/api', () => ({
  refreshAccessToken: vi.fn(),
  authApi: {
    getCurrentUser: vi.fn(),
    login: vi.fn(),
    logout: vi.fn(),
    register: vi.fn(),
    forgotPassword: vi.fn(),
    resetPassword: vi.fn(),
    resendVerification: vi.fn(),
  },
}))

const api = vi.mocked(authApi)
const refresh = vi.mocked(refreshAccessToken)
const USER = { id: 1, email: 'u@example.local', name: 'U', nickname: 'U', emailVerified: true, role: 'USER', createdAt: '2026-01-05T12:00:00' }

// 만료가 먼 토큰(서명은 안 본다)
const validToken = () => `h.${btoa(JSON.stringify({ exp: Math.floor(Date.now() / 1000) + 3600 }))}.s`
const expiredToken = `h.${btoa(JSON.stringify({ exp: 1 }))}.s`
const httpError = (status: number) =>
  new AxiosError('fail', 'ERR', undefined, undefined, { status, data: {}, statusText: '', headers: {}, config: {} } as AxiosResponse)
const CHAT_KEY = 'ggeolmuse_ai_chat'
const savedChat = () => JSON.stringify({ conversationId: 'c', symbol: 'AAPL', turns: [], updatedAt: Date.now() })
const tokenOf = (sub: string) => `h.${btoa(JSON.stringify({ sub, exp: Math.floor(Date.now() / 1000) + 3600 }))}.s`
const ok = <T,>(data: T) => ({ data }) as AxiosResponse<T>

// 로그아웃 뒤 캐시를 볼 수 있게 테스트마다 새 클라이언트
let client: QueryClient
const wrapper = ({ children }: { children: React.ReactNode }) => (
  <QueryClientProvider client={client}>
    <AuthProvider>{children}</AuthProvider>
  </QueryClientProvider>
)
// 첫 확인이 끝날 때까지 대기
const renderAuth = async () => {
  const hook = renderHook(() => useAuth(), { wrapper })
  await waitFor(() => expect(hook.result.current.isLoading).toBe(false))
  return hook
}

beforeEach(() => {
  client = new QueryClient()
  localStorage.clear()
  vi.clearAllMocks()
  api.logout.mockResolvedValue(ok(undefined) as never)
})

describe('AuthProvider 처음 확인', () => {
  it('유효한 토큰이 있으면 내 정보를 받아 로그인 상태가 된다', async () => {
    localStorage.setItem('accessToken', validToken())
    api.getCurrentUser.mockResolvedValue(ok(USER) as never)

    const { result } = await renderAuth()

    expect(result.current.isAuthenticated).toBe(true)
    expect(result.current.user).toEqual(USER)
    expect(result.current.isAdmin).toBe(false)
    expect(refresh).not.toHaveBeenCalled()
  })

  it('예전 버전이 localStorage 에 둔 refresh token 은 지운다(로그인은 유지)', async () => {
    localStorage.setItem('accessToken', validToken())
    localStorage.setItem('refreshToken', 'LEGACY')
    api.getCurrentUser.mockResolvedValue(ok(USER) as never)

    const { result } = await renderAuth()

    expect(localStorage.getItem('refreshToken')).toBeNull()
    expect(result.current.isAuthenticated).toBe(true)
  })

  it('토큰은 있는데 내 정보가 401 이면 토큰을 지우고 로그아웃 상태로 둔다', async () => {
    localStorage.setItem('accessToken', validToken())
    api.getCurrentUser.mockRejectedValue(httpError(401))

    const { result } = await renderAuth()

    expect(result.current.isAuthenticated).toBe(false)
    expect(result.current.user).toBeNull()
    expect(localStorage.getItem('accessToken')).toBeNull()
  })

  it('내 정보 받기가 서버 오류면 로그아웃 상태로 두되 토큰은 남긴다(다음에 다시 확인)', async () => {
    const token = validToken()
    localStorage.setItem('accessToken', token)
    api.getCurrentUser.mockRejectedValue(httpError(503))

    const { result } = await renderAuth()

    expect(result.current.isAuthenticated).toBe(false)
    expect(localStorage.getItem('accessToken')).toBe(token)
  })

  it('갱신이 서버 오류면 토큰을 남긴다(노드가 꺼진 시간 · 롤아웃 중)', async () => {
    localStorage.setItem('accessToken', expiredToken)
    refresh.mockRejectedValue(httpError(503))

    const { result } = await renderAuth()

    expect(result.current.isAuthenticated).toBe(false)
    expect(localStorage.getItem('accessToken')).toBe(expiredToken)
  })

  it('access token 이 아예 없으면 갱신도 내 정보도 묻지 않는다', async () => {
    const { result } = await renderAuth()

    expect(refresh).not.toHaveBeenCalled()
    expect(api.getCurrentUser).not.toHaveBeenCalled()
    expect(result.current.isAuthenticated).toBe(false)
  })

  it('access 가 만료돼도 refresh token 쿠키로 갱신되면 로그인 상태를 이어 간다(새로고침)', async () => {
    localStorage.setItem('accessToken', expiredToken)
    refresh.mockImplementation(async () => {
      localStorage.setItem('accessToken', validToken())
      return 'NEW'
    })
    api.getCurrentUser.mockResolvedValue(ok(USER) as never)

    const { result } = await renderAuth()

    expect(refresh).toHaveBeenCalledTimes(1)
    expect(result.current.isAuthenticated).toBe(true)
    expect(result.current.user).toEqual(USER)
  })

  it.each([
    ['토큰이 없으면', () => {}],
    ['세션이 끝나 갱신하지 못하면', () => {
      localStorage.setItem('accessToken', expiredToken)
      refresh.mockRejectedValue(httpError(401))
    }],
  ])('처음 확인에서 %s 이 기기에 남은 AI 대화를 지운다', async (_, prepare) => {
    prepare()
    localStorage.setItem('ggeolmuse_ai_chat', JSON.stringify({ conversationId: 'c', symbol: 'AAPL', turns: [], updatedAt: Date.now() }))

    const { result } = await renderAuth()

    expect(result.current.isAuthenticated).toBe(false)
    expect(localStorage.getItem('ggeolmuse_ai_chat')).toBeNull()
  })

  it('갱신도 실패하면(쿠키 없음 · 세션 끝) 토큰을 지우고 로그아웃 상태로 둔다', async () => {
    localStorage.setItem('accessToken', expiredToken)
    refresh.mockRejectedValue(httpError(401))

    const { result } = await renderAuth()

    expect(api.getCurrentUser).not.toHaveBeenCalled()
    expect(result.current.isAuthenticated).toBe(false)
    expect(localStorage.getItem('accessToken')).toBeNull()
  })

  it.each([
    ['갱신을 거절당하면', expiredToken, () => refresh.mockRejectedValue(httpError(401))],
    ['갱신이 서버 오류면', expiredToken, () => refresh.mockRejectedValue(httpError(503))],
    ['토큰이 없으면', null, () => {}],
  ])('%s 확인하는 사이 받던 공개 시세를 그대로 보인다', async (_, token, arrange) => {
    if (token) localStorage.setItem('accessToken', token)
    arrange()
    let give!: (price: string) => void
    const Quote = () => <p>{useQuery({ queryKey: ['quote'], queryFn: () => new Promise<string>((r) => { give = r }) }).data ?? '로딩'}</p>
    const Status = () => <p>{useAuth().isLoading ? '확인 중' : '확인 끝'}</p>
    render(wrapper({ children: <><Quote /><Status /></> }))
    await screen.findByText('확인 끝')

    act(() => give('238.15'))

    expect(await screen.findByText('238.15')).toBeInTheDocument()
  })

  it.each([[503, true], [401, false]])('내 정보 받기가 %i 면 남은 AI 대화를 둔다: %s', async (status, kept) => {
    localStorage.setItem('accessToken', validToken())
    localStorage.setItem(CHAT_KEY, savedChat())
    api.getCurrentUser.mockRejectedValue(httpError(status))

    await renderAuth()

    expect(localStorage.getItem(CHAT_KEY) !== null).toBe(kept)
  })

  it('관리자면 isAdmin 이 참이다', async () => {
    localStorage.setItem('accessToken', validToken())
    api.getCurrentUser.mockResolvedValue(ok({ ...USER, role: 'ADMIN' }) as never)

    const { result } = await renderAuth()

    expect(result.current.isAdmin).toBe(true)
  })
})

describe('AuthProvider 로그인', () => {
  it('access token 만 저장하고(refresh 는 서버가 쿠키로 심는다) 내 정보를 받아 로그인 상태가 된다', async () => {
    api.login.mockResolvedValue(ok({ accessToken: 'A1', expiresIn: 3600 }) as never)
    api.getCurrentUser.mockResolvedValue(ok(USER) as never)
    const { result } = await renderAuth()

    await act(() => result.current.login('u@example.local', 'pw'))

    expect(api.login).toHaveBeenCalledWith({ email: 'u@example.local', password: 'pw' })
    expect(localStorage.getItem('accessToken')).toBe('A1')
    expect(localStorage.getItem('refreshToken')).toBeNull()
    expect(result.current.isAuthenticated).toBe(true)
    expect(result.current.user).toEqual(USER)
  })

  it.each([['same', true], ['other', false]])('앞 사용자의 토큰이 남은 채 %s 로 로그인하면 AI 대화를 둔다: %s', async (sub, kept) => {
    localStorage.setItem('accessToken', tokenOf('same'))
    localStorage.setItem(CHAT_KEY, savedChat())
    api.getCurrentUser.mockRejectedValueOnce(httpError(503)).mockResolvedValue(ok(USER) as never)
    const { result } = await renderAuth()
    api.login.mockResolvedValue(ok({ accessToken: tokenOf(sub), expiresIn: 3600 }) as never)

    await act(() => result.current.login('u@example.local', 'pw'))

    expect(localStorage.getItem(CHAT_KEY) !== null).toBe(kept)
  })

  it.each([401, 500])('%i 이면 다시 보내지 않고 예외가 나며 토큰을 지운다', async (status) => {
    api.login.mockRejectedValue(httpError(status))
    const { result } = await renderAuth()

    await act(() => expect(result.current.login('u@example.local', 'bad')).rejects.toMatchObject({ response: { status } }))

    expect(api.login).toHaveBeenCalledTimes(1)
    expect(result.current.isAuthenticated).toBe(false)
    expect(localStorage.getItem('accessToken')).toBeNull()
  })
})

describe('AuthProvider 로그아웃', () => {
  const loggedIn = async () => {
    localStorage.setItem('accessToken', validToken())
    api.getCurrentUser.mockResolvedValue(ok(USER) as never)
    const hook = await renderAuth()
    expect(hook.result.current.isAuthenticated).toBe(true)
    return hook
  }

  it('logout 은 access token 을 지우고 서버에 쿠키 세션 종료를 보낸다', async () => {
    const { result } = await loggedIn()

    act(() => result.current.logout())

    expect(result.current.isAuthenticated).toBe(false)
    expect(result.current.user).toBeNull()
    expect(localStorage.getItem('accessToken')).toBeNull()
    expect(api.logout).toHaveBeenCalledWith()
  })

  it('서버 로그아웃이 실패해도 화면은 로그아웃 상태다', async () => {
    const warn = vi.spyOn(console, 'warn').mockImplementation(() => {})
    api.logout.mockRejectedValue(httpError(500))
    const { result } = await loggedIn()

    act(() => result.current.logout())

    await waitFor(() => expect(warn).toHaveBeenCalled())
    expect(result.current.isAuthenticated).toBe(false)
    warn.mockRestore()
  })

  it('인터셉터가 보낸 auth:logout 이벤트를 받으면 토큰을 지우고 로그아웃 상태로 둔다', async () => {
    const { result } = await loggedIn()

    act(() => { window.dispatchEvent(new CustomEvent('auth:logout')) })

    expect(result.current.isAuthenticated).toBe(false)
    expect(result.current.user).toBeNull()
    expect(localStorage.getItem('accessToken')).toBeNull()
  })

  it('로그인된 채 다시 로그인하다 실패하면 앞 사용자의 조회 결과를 비운다', async () => {
    const { result } = await loggedIn()
    client.setQueryData(['accounts', 'list'], [{ accountId: 1 }])
    api.login.mockRejectedValue(httpError(503))

    await act(async () => {
      await expect(result.current.login('u@example.local', 'pw')).rejects.toThrow()
    })

    expect(result.current.isAuthenticated).toBe(false)
    expect(client.getQueryData(['accounts', 'list'])).toBeUndefined()
  })

  it('서버에 닿지 못한 로그아웃은 다음에 앱을 열 때 다시 보내고, 성공하면 더 보내지 않는다', async () => {
    const { result, unmount } = await loggedIn()
    api.logout.mockRejectedValueOnce(new Error('network'))
    await act(async () => result.current.logout())
    unmount()

    const again = await renderAuth()
    expect(api.logout).toHaveBeenCalledTimes(2)
    again.unmount()

    await renderAuth()
    expect(api.logout).toHaveBeenCalledTimes(2)
  })

  it('구글 로그인에서 돌아온 화면에서는 남은 로그아웃을 보내지 않는다(새 세션 쿠키가 지워짐)', async () => {
    localStorage.setItem('pendingLogout', '1')
    window.history.pushState({}, '', '/oauth/callback?code=c')
    const callback = await renderAuth()
    expect(api.logout).not.toHaveBeenCalled()
    callback.unmount()

    window.history.pushState({}, '', '/')
    await renderAuth()
    expect(api.logout).toHaveBeenCalledTimes(1)
  })

  it('로그아웃이 실패한 뒤 새로 로그인하면 그 로그아웃을 다시 보내지 않는다', async () => {
    const { result, unmount } = await loggedIn()
    api.logout.mockRejectedValueOnce(new Error('network'))
    await act(async () => result.current.logout())
    api.login.mockResolvedValue(ok({ accessToken: validToken() }) as never)
    await act(async () => result.current.login('u@example.local', 'pw'))
    unmount()

    await renderAuth()
    expect(api.logout).toHaveBeenCalledTimes(1)
  })

  it('logout 하면 앞 사용자의 조회 결과(쿼리 캐시)를 비운다', async () => {
    const { result } = await loggedIn()
    client.setQueryData(['accounts', 'list'], [{ accountId: 1 }])

    act(() => result.current.logout())

    expect(client.getQueryData(['accounts', 'list'])).toBeUndefined()
  })

  it('logout · auth:logout 모두 이 기기에 남은 AI 대화를 지운다', async () => {
    const saved = JSON.stringify({ conversationId: 'c', symbol: 'AAPL', turns: [], updatedAt: Date.now() })
    localStorage.setItem('accessToken', validToken())
    api.getCurrentUser.mockResolvedValue(ok(USER) as never)
    api.logout.mockResolvedValue(ok(undefined) as never)
    const { result } = await renderAuth()

    localStorage.setItem('ggeolmuse_ai_chat', saved)
    act(() => result.current.logout())
    expect(localStorage.getItem('ggeolmuse_ai_chat')).toBeNull()

    localStorage.setItem('ggeolmuse_ai_chat', saved)
    act(() => { window.dispatchEvent(new Event('auth:logout')) })
    expect(localStorage.getItem('ggeolmuse_ai_chat')).toBeNull()
  })

  it('auth:logout 이벤트로 로그아웃해도 쿼리 캐시를 비운다', async () => {
    const { result } = await loggedIn()
    client.setQueryData(['accounts', 'list'], [{ accountId: 1 }])

    act(() => { window.dispatchEvent(new CustomEvent('auth:logout')) })

    expect(result.current.isAuthenticated).toBe(false)
    expect(client.getQueryData(['accounts', 'list'])).toBeUndefined()
  })
})

describe('AuthProvider 다른 탭', () => {
  const storageEvent = (newValue: string | null, oldValue: string | null = null) =>
    window.dispatchEvent(new StorageEvent('storage', { key: 'accessToken', newValue, oldValue }))
  // 그 사용자(sub)의 유효한 토큰(같은 사용자도 갱신마다 글자가 다름)
  const tokenOf = (sub: string, n = 0) =>
    `h.${btoa(JSON.stringify({ sub, exp: Math.floor(Date.now() / 1000) + 3600 + n }))}.s`

  it('다른 탭이 같은 사용자 토큰만 갱신하면 캐시를 그대로 두고 내 정보도 다시 받지 않는다', async () => {
    const first = tokenOf('kc-1')
    localStorage.setItem('accessToken', first)
    api.getCurrentUser.mockResolvedValue(ok(USER) as never)
    await renderAuth()
    client.setQueryData(['accounts'], [1])
    api.getCurrentUser.mockClear()

    const renewed = tokenOf('kc-1', 60)
    localStorage.setItem('accessToken', renewed)
    act(() => storageEvent(renewed, first))

    expect(client.getQueryData(['accounts'])).toEqual([1])
    expect(api.getCurrentUser).not.toHaveBeenCalled()
  })

  it('다른 탭이 로그아웃하면 이 탭도 로그아웃하고 캐시를 비운다', async () => {
    localStorage.setItem('accessToken', validToken())
    api.getCurrentUser.mockResolvedValue(ok(USER) as never)
    const { result } = await renderAuth()
    client.setQueryData(['accounts'], [1])

    localStorage.removeItem('accessToken')
    act(() => storageEvent(null))

    await waitFor(() => expect(result.current.isAuthenticated).toBe(false))
    expect(client.getQueryData(['accounts'])).toBeUndefined()
  })

  it('다른 탭이 다른 계정으로 로그인하면 캐시를 비우고 내 정보를 다시 받는다', async () => {
    localStorage.setItem('accessToken', validToken())
    api.getCurrentUser.mockResolvedValueOnce(ok(USER) as never)
    const { result } = await renderAuth()
    client.setQueryData(['accounts'], [1])
    const other = { ...USER, id: 2, email: 'o@example.local' }
    api.getCurrentUser.mockResolvedValueOnce(ok(other) as never)

    const next = tokenOf('kc-2')
    localStorage.setItem('accessToken', next)
    act(() => storageEvent(next, tokenOf('kc-1')))

    // 새 내 정보가 올 때까지 로그아웃 상태라 고른 계좌 · AI 대화를 비움
    expect(result.current.isAuthenticated).toBe(false)
    expect(result.current.user).toBeNull()
    await waitFor(() => expect(result.current.user).toEqual(other))
    expect(result.current.isAuthenticated).toBe(true)
    expect(client.getQueryData(['accounts'])).toBeUndefined()
  })
})

describe('AuthProvider 계정 요청', () => {
  it('회원가입 · 비밀번호 찾기 · 재설정 · 인증 메일 재발송을 그대로 넘긴다', async () => {
    api.register.mockResolvedValue(ok(undefined) as never)
    api.forgotPassword.mockResolvedValue(ok(undefined) as never)
    api.resetPassword.mockResolvedValue(ok(undefined) as never)
    api.resendVerification.mockResolvedValue(ok(undefined) as never)
    const { result } = await renderAuth()

    await act(async () => {
      await result.current.signup('n@example.local', 'pw', '닉')
      await result.current.forgotPassword('n@example.local')
      await result.current.resetPassword('RESET', 'pw2')
      await result.current.resendVerificationEmail('n@example.local')
    })

    expect(api.register).toHaveBeenCalledWith({ email: 'n@example.local', password: 'pw', nickname: '닉' })
    expect(api.forgotPassword).toHaveBeenCalledWith({ email: 'n@example.local' })
    expect(api.resetPassword).toHaveBeenCalledWith({ token: 'RESET', newPassword: 'pw2' })
    expect(api.resendVerification).toHaveBeenCalledWith({ email: 'n@example.local' })
    // 회원가입은 이메일 인증 전이라 로그인 안 함
    expect(result.current.isAuthenticated).toBe(false)
  })

  it('요청이 실패해도 로딩을 끈다', async () => {
    api.register.mockRejectedValue(httpError(409))
    const { result } = await renderAuth()

    await act(() => expect(result.current.signup('n@example.local', 'pw', '닉')).rejects.toBeTruthy())

    expect(result.current.isLoading).toBe(false)
  })
})
