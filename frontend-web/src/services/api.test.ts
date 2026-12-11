import { describe, it, expect, vi, beforeEach, afterEach } from 'vitest'
import type { AxiosAdapter, InternalAxiosRequestConfig } from 'axios'

// axios 기본 어댑터를 가짜로 바꾼 뒤 api.ts 를 새로 불러 모듈 안 apiClient 가 그 어댑터를 물려받게(갱신 대기열 같은 모듈 상태도 테스트마다 새로)

interface Call {
  method: string
  url: string
  auth?: string
  body?: unknown
  credentials?: boolean
  params?: unknown
  idempotencyKey?: string
}

type Reply = { status: number; data?: unknown } | ((config: InternalAxiosRequestConfig) => { status: number; data?: unknown } | Promise<{ status: number; data?: unknown }>)

async function setup(routes: Record<string, Reply[]>) {
  vi.resetModules()
  const axios = (await import('axios')).default
  const { AxiosError } = await import('axios')
  const calls: Call[] = []
  const adapter: AxiosAdapter = async (config) => {
    const key = `${config.method?.toUpperCase()} ${config.url}`
    const body = typeof config.data === 'string' ? JSON.parse(config.data) : config.data
    calls.push({ method: config.method!.toUpperCase(), url: config.url!, auth: config.headers?.Authorization as string | undefined, body, credentials: config.withCredentials, params: config.params, idempotencyKey: config.headers?.['Idempotency-Key'] as string | undefined })
    const queue = routes[key]
    if (!queue?.length) throw new Error(`준비 안 된 요청: ${key}`)
    const next = queue.length > 1 ? queue.shift()! : queue[0]
    const { status, data } = typeof next === 'function' ? await next(config) : next
    const response = { data, status, statusText: String(status), headers: {}, config, request: {} }
    if (status >= 200 && status < 300) return response
    throw new AxiosError(`Request failed with status code ${status}`, AxiosError.ERR_BAD_RESPONSE, config, {}, response)
  }
  axios.defaults.adapter = adapter
  const api = await import('./api')
  // 관리자 · AI 채팅 클라이언트도 같은 api 모듈(같은 갱신 상태)
  const admin = await import('./adminApi')
  const chat = await import('./aiChatApi')
  return { api, admin, chat, calls }
}

describe('api 요청 인터셉터', () => {
  beforeEach(() => localStorage.clear())

  it('보호된 API 에는 저장된 access token 을 싣는다', async () => {
    localStorage.setItem('accessToken', 'A1')
    const { api, calls } = await setup({ 'GET /users/me': [{ status: 200, data: { id: 1 } }] })

    await api.authApi.getCurrentUser()

    expect(calls[0].auth).toBe('Bearer A1')
  })

  it.each([
    ['시세', (api: typeof import('./api')) => api.stockApi.getAllSymbols(), 'GET /market/symbols'],
    ['로그인', (api: typeof import('./api')) => api.authApi.login({ email: 'a@b.c', password: 'x' }), 'POST /auth/login'],
    ['구글 코드 교환', (api: typeof import('./api')) => api.authApi.exchangeGoogleCode({ code: 'c', codeVerifier: 'v', redirectUri: 'r' }), 'POST /auth/social/google/token'],
  ])('공개 API(%s)에는 토큰을 싣지 않는다', async (_name, call, key) => {
    localStorage.setItem('accessToken', 'A1')
    const { api, calls } = await setup({ [key]: [{ status: 200, data: {} }] })

    await call(api)

    expect(calls[0].auth).toBeUndefined()
  })

  it.each([
    ['단순', (api: typeof import('./api')) => api.backtestApi.runSimulation({} as never), 'POST /trading-simulation/simulation'],
    ['적립식', (api: typeof import('./api')) => api.backtestApi.runDcaStrategy({} as never), 'POST /analysis/strategy/dca'],
  ])('백테스트(%s)는 로그인했으면 토큰을 실어 보낸다', async (_name, call, key) => {
    localStorage.setItem('accessToken', 'A1')
    const { api, calls } = await setup({ [key]: [{ status: 200, data: {} }] })

    await call(api)

    expect(calls[0].auth).toBe('Bearer A1')
  })

  it('이력 조회는 페이지 번호와 크기만 보내고 토큰을 싣는다', async () => {
    localStorage.setItem('accessToken', 'A1')
    const { api, calls } = await setup({ 'GET /backtest/history': [{ status: 200, data: { content: [] } }] })

    await api.backtestApi.getHistory(2, 5)

    expect(calls[0].params).toEqual({ page: 2, size: 5 })
    expect(calls[0].auth).toBe('Bearer A1')
  })

  it('한 종목 기간 시세는 종목을 주소에 넣고 기간만 쿼리로 보내며 토큰을 싣지 않는다', async () => {
    localStorage.setItem('accessToken', 'A1')
    const { api, calls } = await setup({ 'GET /market/ohlc/%5EGSPC/range': [{ status: 200, data: [] }] })

    await api.stockApi.getOHLCData('^GSPC', '2024-01-01', '2024-03-31')

    expect(calls[0].params).toEqual({ startDate: '2024-01-01', endDate: '2024-03-31' })
    expect(calls[0].auth).toBeUndefined()
  })

  it.each([
    ['대화 시작',(chat: typeof import('./aiChatApi')) => chat.aiChatApi.startConversation('AAPL'), 'POST /chat/conversations'],
    ['질문', (chat: typeof import('./aiChatApi')) => chat.aiChatApi.ask('c1', '안녕'), 'POST /chat'],
    ['남은 횟수', (chat: typeof import('./aiChatApi')) => chat.aiChatApi.quota(), 'GET /chat/quota'],
  ])('AI 채팅 %s 요청은 그 경로로 토큰을 실어 보낸다', async (_name, call, key) => {
    localStorage.setItem('accessToken', 'A1')
    const { chat, calls } = await setup({ [key]: [{ status: 200, data: {} }] })

    await call(chat)

    expect(calls.map((c) => `${c.method} ${c.url}`)).toEqual([key])
    expect(calls[0].auth).toBe('Bearer A1')
  })

  it('관리자 시장 요청은 주소에 /market/ 이 있어도 토큰을 실어 보낸다', async () => {
    localStorage.setItem('accessToken', 'A1')
    const { admin, calls } = await setup({ 'GET /admin/market/fx/collect': [{ status: 200, data: {} }] })

    await admin.marketAdminApi.findFxCollect()

    expect(calls[0].auth).toBe('Bearer A1')
  })

  it('토큰이 없으면 헤더를 비운다', async () => {
    const { api, calls } = await setup({ 'GET /users/me': [{ status: 200, data: {} }] })

    await api.authApi.getCurrentUser()

    expect(calls[0].auth).toBeUndefined()
  })

  it('로그인 · 갱신 · 로그아웃 · 구글 교환만 refresh token 쿠키를 싣고(withCredentials), 다른 요청은 싣지 않는다', async () => {
    const { api, calls } = await setup({
      'POST /auth/login': [{ status: 200, data: { accessToken: 'A', expiresIn: 3600 } }],
      'POST /auth/refresh': [{ status: 200, data: { accessToken: 'A', expiresIn: 3600 } }],
      'POST /auth/logout': [{ status: 204 }],
      'POST /auth/social/google/token': [{ status: 200, data: { accessToken: 'A', expiresIn: 3600 } }],
      'GET /users/me': [{ status: 200, data: {} }],
    })

    await api.authApi.login({ email: 'a@b.c', password: 'x' })
    await api.authApi.refreshToken()
    await api.authApi.logout()
    await api.authApi.exchangeGoogleCode({ code: 'c', codeVerifier: 'v', redirectUri: 'r' })
    await api.authApi.getCurrentUser()

    expect(calls.map((c) => `${c.url} ${c.credentials ? '쿠키' : '-'}`)).toEqual([
      '/auth/login 쿠키', '/auth/refresh 쿠키', '/auth/logout 쿠키', '/auth/social/google/token 쿠키', '/users/me -',
    ])
    // refresh token 은 본문에도 localStorage 에도 없음
    expect(calls[1].body).toBeFalsy()
    expect(localStorage.getItem('refreshToken')).toBeNull()
  })
})

describe('api 응답 인터셉터 · 401', () => {
  let logouts = 0
  const onLogout = () => { logouts++ }

  beforeEach(() => {
    localStorage.clear()
    logouts = 0
    window.addEventListener('auth:logout', onLogout)
  })
  afterEach(() => {
    window.removeEventListener('auth:logout', onLogout)
    Reflect.deleteProperty(navigator, 'locks')
  })

  it('refresh token 쿠키로 새 access token 을 받아 저장하고 원래 요청을 다시 보낸다', async () => {
    localStorage.setItem('accessToken', 'OLD')
    const { api, calls } = await setup({
      'GET /users/me': [{ status: 401 }, { status: 200, data: { id: 7 } }],
      'POST /auth/refresh': [{ status: 200, data: { accessToken: 'NEW', expiresIn: 3600 } }],
    })

    const res = await api.authApi.getCurrentUser()

    expect(res.data).toEqual({ id: 7 })
    // 갱신 요청에도 만료된 토큰이 실림(/api/auth/** 는 게이트웨이 공개 체인이라 JWT 검사 없음)
    expect(calls.map((c) => `${c.method} ${c.url} ${c.auth ?? '-'}`)).toEqual([
      'GET /users/me Bearer OLD',
      'POST /auth/refresh Bearer OLD',
      'GET /users/me Bearer NEW',
    ])
    expect(calls[1].credentials).toBe(true)
    expect(localStorage.getItem('accessToken')).toBe('NEW')
    expect(logouts).toBe(0)
  })

  it('토큰을 갱신한 뒤 다시 보낸 매수 · 매도도 같은 중복 요청 키를 싣는다', async () => {
    localStorage.setItem('accessToken', 'OLD')
    const { api, calls } = await setup({
      'POST /trade/buy': [{ status: 401 }, { status: 200, data: { id: 1 } }],
      'POST /trade/sell': [{ status: 401 }, { status: 200, data: { id: 2 } }],
      'POST /auth/refresh': [{ status: 200, data: { accessToken: 'NEW', expiresIn: 3600 } }],
    })
    const order = { accountId: 3, symbol: 'AAPL', quantity: 1, tradeDate: '2026-11-06', priceType: 'CLOSE' as const }

    await api.tradeApi.buy(order, 'key-buy')
    await api.tradeApi.sell(order, 'key-sell')

    expect(calls.filter((c) => c.url.startsWith('/trade/')).map((c) => `${c.url} ${c.auth} ${c.idempotencyKey}`)).toEqual([
      '/trade/buy Bearer OLD key-buy',
      '/trade/buy Bearer NEW key-buy',
      '/trade/sell Bearer NEW key-sell',
      '/trade/sell Bearer NEW key-sell',
    ])
  })

  it('갱신하는 동안 온 401 은 기다렸다가 새 토큰으로 다시 보낸다. 갱신은 한 번만 한다', async () => {
    localStorage.setItem('accessToken', 'OLD')
    let releaseRefresh!: () => void
    const refreshGate = new Promise<void>((resolve) => { releaseRefresh = resolve })
    const { api, calls } = await setup({
      'GET /users/me': [{ status: 401 }, { status: 200, data: { id: 7 } }],
      'GET /accounts': [{ status: 401 }, { status: 200, data: [] }],
      'POST /auth/refresh': [async () => { await refreshGate; return { status: 200, data: { accessToken: 'NEW', expiresIn: 3600 } } }],
    })

    const first = api.authApi.getCurrentUser()
    // 첫 요청이 갱신을 시작한 뒤 두 번째 401
    await vi.waitFor(() => expect(calls.some((c) => c.url === '/auth/refresh')).toBe(true))
    const second = api.accountsApi.getAccounts()
    await vi.waitFor(() => expect(calls.filter((c) => c.url === '/accounts')).toHaveLength(1))
    releaseRefresh()

    await expect(first).resolves.toMatchObject({ data: { id: 7 } })
    await expect(second).resolves.toMatchObject({ data: [] })
    expect(calls.filter((c) => c.url === '/auth/refresh')).toHaveLength(1)
    expect(calls.filter((c) => c.auth === 'Bearer NEW').map((c) => c.url).sort()).toEqual(['/accounts', '/users/me'])
  })

  it('다른 탭이 잠금을 쥔 사이 먼저 갱신했으면, 그 탭이 저장한 access token 을 쓰고 다시 갱신하지 않는다(회전된 토큰 재사용 방지)', async () => {
    localStorage.setItem('accessToken', 'OLD')
    // 잠금을 기다리는 동안 다른 탭이 갱신을 끝내고 새 access token 을 저장한 상황
    Object.defineProperty(navigator, 'locks', {
      configurable: true,
      value: {
        request: async (_name: string, callback: () => Promise<unknown>) => {
          localStorage.setItem('accessToken', 'FROM_OTHER_TAB')
          return callback()
        },
      },
    })
    const { api, calls } = await setup({
      'GET /users/me': [{ status: 401 }, { status: 200, data: { id: 7 } }],
      'POST /auth/refresh': [{ status: 200, data: { accessToken: 'NEW', expiresIn: 3600 } }],
    })

    await expect(api.authApi.getCurrentUser()).resolves.toMatchObject({ data: { id: 7 } })

    expect(calls.map((c) => `${c.url} ${c.auth ?? '-'}`)).toEqual(['/users/me Bearer OLD', '/users/me Bearer FROM_OTHER_TAB'])
  })

  it('잠금을 쥔 탭이 처음 갱신하는 것이면 갱신한다', async () => {
    localStorage.setItem('accessToken', 'OLD')
    const lockNames: string[] = []
    Object.defineProperty(navigator, 'locks', {
      configurable: true,
      value: { request: async (name: string, callback: () => Promise<unknown>) => { lockNames.push(name); return callback() } },
    })
    const { api, calls } = await setup({
      'GET /users/me': [{ status: 401 }, { status: 200, data: { id: 7 } }],
      'POST /auth/refresh': [{ status: 200, data: { accessToken: 'NEW', expiresIn: 3600 } }],
    })

    await api.authApi.getCurrentUser()

    expect(lockNames).toEqual(['ggeolmuse-token-refresh'])
    expect(calls.filter((c) => c.url === '/auth/refresh')).toHaveLength(1)
    expect(localStorage.getItem('accessToken')).toBe('NEW')
  })

  it('갱신이 401 이면(쿠키 없음 · 세션 끝) access token 을 지우고 로그아웃한다. 기다리던 요청도 같이 실패한다', async () => {
    localStorage.setItem('accessToken', 'OLD')
    let releaseRefresh!: () => void
    const refreshGate = new Promise<void>((resolve) => { releaseRefresh = resolve })
    const { api, calls } = await setup({
      'GET /users/me': [{ status: 401 }],
      'GET /accounts': [{ status: 401 }],
      'POST /auth/refresh': [async () => { await refreshGate; return { status: 401 } }],
    })

    const first = api.authApi.getCurrentUser()
    await vi.waitFor(() => expect(calls.some((c) => c.url === '/auth/refresh')).toBe(true))
    const second = api.accountsApi.getAccounts()
    await vi.waitFor(() => expect(calls.filter((c) => c.url === '/accounts')).toHaveLength(1))
    releaseRefresh()

    await expect(first).rejects.toMatchObject({ config: { url: '/auth/refresh' } })
    await expect(second).rejects.toMatchObject({ config: { url: '/auth/refresh' } })
    expect(localStorage.getItem('accessToken')).toBeNull()
    expect(logouts).toBe(1)
  })

  it('갱신이 서버 오류 · 연결 실패면 토큰을 두고 로그아웃하지 않는다(다음 요청에서 다시 갱신)', async () => {
    localStorage.setItem('accessToken', 'OLD')
    const { api } = await setup({
      'GET /users/me': [{ status: 401 }],
      'POST /auth/refresh': [{ status: 503 }],
    })

    await expect(api.authApi.getCurrentUser()).rejects.toMatchObject({ config: { url: '/auth/refresh' } })
    expect(localStorage.getItem('accessToken')).toBe('OLD')
    expect(logouts).toBe(0)
  })

  it('갱신하는 사이 로그아웃했으면 늦게 온 새 토큰을 저장하지 않는다', async () => {
    localStorage.setItem('accessToken', 'OLD')
    let releaseRefresh!: () => void
    const refreshGate = new Promise<void>((resolve) => { releaseRefresh = resolve })
    const { api, calls } = await setup({
      'GET /users/me': [{ status: 401 }, { status: 200, data: {} }],
      'POST /auth/refresh': [async () => { await refreshGate; return { status: 200, data: { accessToken: 'NEW', expiresIn: 900 } } }],
    })

    const pending = api.authApi.getCurrentUser().catch(() => undefined)
    await vi.waitFor(() => expect(calls.some((c) => c.url === '/auth/refresh')).toBe(true))
    localStorage.removeItem('accessToken')
    releaseRefresh()
    await pending

    expect(localStorage.getItem('accessToken')).toBeNull()
  })

  it('토큰 없이도 되는 백테스트는 갱신이 실패하면 로그아웃하고 토큰 없이 한 번 더 보낸다', async () => {
    localStorage.setItem('accessToken', 'OLD')
    const { api, calls } = await setup({
      'POST /trading-simulation/simulation': [{ status: 401 }, { status: 200, data: { symbol: 'AAPL' } }],
      'POST /auth/refresh': [{ status: 401 }],
    })

    const res = await api.backtestApi.runSimulation({} as never)

    expect(res.data).toEqual({ symbol: 'AAPL' })
    expect(calls.map((c) => `${c.method} ${c.url} ${c.auth ?? '-'}`)).toEqual([
      'POST /trading-simulation/simulation Bearer OLD',
      'POST /auth/refresh Bearer OLD',
      'POST /trading-simulation/simulation -',
    ])
    expect(localStorage.getItem('accessToken')).toBeNull()
    expect(logouts).toBe(1)
  })

  it('갱신을 기다리던 백테스트도 갱신이 실패하면 토큰 없이 다시 보낸다', async () => {
    localStorage.setItem('accessToken', 'OLD')
    let releaseRefresh!: () => void
    const refreshGate = new Promise<void>((resolve) => { releaseRefresh = resolve })
    const { api, calls } = await setup({
      'GET /users/me': [{ status: 401 }],
      'POST /analysis/strategy/dca': [{ status: 401 }, { status: 200, data: { strategyType: 'DCA' } }],
      'POST /auth/refresh': [async () => { await refreshGate; return { status: 401 } }],
    })

    const first = api.authApi.getCurrentUser()
    await vi.waitFor(() => expect(calls.some((c) => c.url === '/auth/refresh')).toBe(true))
    const dca = api.backtestApi.runDcaStrategy({} as never)
    await vi.waitFor(() => expect(calls.filter((c) => c.url === '/analysis/strategy/dca')).toHaveLength(1))
    releaseRefresh()

    await expect(first).rejects.toMatchObject({ config: { url: '/auth/refresh' } })
    await expect(dca).resolves.toMatchObject({ data: { strategyType: 'DCA' } })
    expect(calls.filter((c) => c.url === '/analysis/strategy/dca').map((c) => c.auth ?? '-')).toEqual(['Bearer OLD', '-'])
    expect(logouts).toBe(1)
  })

  it('토큰 없이 다시 보낸 백테스트가 또 401 이면 갱신을 다시 하지 않고 실패한다', async () => {
    localStorage.setItem('accessToken', 'OLD')
    let releaseRefresh!: () => void
    const refreshGate = new Promise<void>((resolve) => { releaseRefresh = resolve })
    const { api, calls } = await setup({
      'GET /users/me': [{ status: 401 }],
      'POST /analysis/strategy/dca': [{ status: 401 }],
      'POST /auth/refresh': [async () => { await refreshGate; return { status: 401 } }],
    })

    const first = api.authApi.getCurrentUser()
    await vi.waitFor(() => expect(calls.some((c) => c.url === '/auth/refresh')).toBe(true))
    const dca = api.backtestApi.runDcaStrategy({} as never)
    await vi.waitFor(() => expect(calls.filter((c) => c.url === '/analysis/strategy/dca')).toHaveLength(1))
    releaseRefresh()

    await expect(first).rejects.toMatchObject({ config: { url: '/auth/refresh' } })
    await expect(dca).rejects.toMatchObject({ response: { status: 401 } })
    expect(calls.filter((c) => c.url === '/auth/refresh')).toHaveLength(1)
  })

  it('새 토큰으로 다시 보낸 요청도 401 이면 access token 을 지우고 로그아웃한다', async () => {
    localStorage.setItem('accessToken', 'OLD')
    const { api, calls } = await setup({
      'GET /users/me': [{ status: 401 }],
      'POST /auth/refresh': [{ status: 200, data: { accessToken: 'NEW', expiresIn: 3600 } }],
    })

    await expect(api.authApi.getCurrentUser()).rejects.toMatchObject({ response: { status: 401 } })

    expect(calls.map((c) => c.url)).toEqual(['/users/me', '/auth/refresh', '/users/me'])
    expect(localStorage.getItem('accessToken')).toBeNull()
    expect(logouts).toBe(1)
  })

  it('로그아웃 요청의 401 은 갱신하지 않고 그대로 돌려준다', async () => {
    const { api, calls } = await setup({ 'POST /auth/logout': [{ status: 401 }] })

    await expect(api.authApi.logout()).rejects.toMatchObject({ response: { status: 401 } })

    expect(calls.map((c) => c.url)).toEqual(['/auth/logout'])
  })

  it('관리자 · AI 채팅 요청도 401 이면 같은 갱신을 거쳐 그 클라이언트로 다시 보낸다. 셋이 함께 401 이어도 갱신은 한 번', async () => {
    localStorage.setItem('accessToken', 'OLD')
    let releaseRefresh!: () => void
    const refreshGate = new Promise<void>((resolve) => { releaseRefresh = resolve })
    const { api, admin, chat, calls } = await setup({
      'GET /users/me': [{ status: 401 }, { status: 200, data: { id: 7 } }],
      'GET /admin/users/stats': [{ status: 401 }, { status: 200, data: { totalUsers: 3 } }],
      'POST /chat': [{ status: 401 }, { status: 200, data: { answer: 'ok', remaining: 4, conversation_id: 'c1', symbol: 'AAPL', rejected: null } }],
      'POST /auth/refresh': [async () => { await refreshGate; return { status: 200, data: { accessToken: 'NEW', expiresIn: 3600 } } }],
    })

    const me = api.authApi.getCurrentUser()
    await vi.waitFor(() => expect(calls.some((c) => c.url === '/auth/refresh')).toBe(true))
    const stats = admin.userAdminApi.getUserStats()
    const answer = chat.aiChatApi.ask('c1', '안녕')
    await vi.waitFor(() => expect(calls.filter((c) => c.url === '/admin/users/stats' || c.url === '/chat')).toHaveLength(2))
    releaseRefresh()

    await expect(me).resolves.toMatchObject({ data: { id: 7 } })
    await expect(stats).resolves.toEqual({ totalUsers: 3 })
    await expect(answer).resolves.toMatchObject({ data: { answer: 'ok' } })
    expect(calls.filter((c) => c.url === '/auth/refresh')).toHaveLength(1)
    expect(calls.filter((c) => c.auth === 'Bearer NEW').map((c) => c.url).sort()).toEqual(['/admin/users/stats', '/chat', '/users/me'])
  })

  it('로그인 요청의 401 은 갱신 · 로그아웃 없이 그대로 돌려준다', async () => {
    const { api, calls } = await setup({ 'POST /auth/login': [{ status: 401 }] })

    await expect(api.authApi.login({ email: 'a@b.c', password: 'x' })).rejects.toMatchObject({ response: { status: 401 } })

    expect(calls).toHaveLength(1)
    expect(logouts).toBe(0)
  })
})

describe('api 응답 인터셉터 · 거래 400', () => {
  afterEach(() => vi.restoreAllMocks())

  it('매수 · 매도 400 은 서버 detail 을 경고로 남기고 그대로 돌려준다', async () => {
    const warn = vi.spyOn(console, 'warn').mockImplementation(() => {})
    const { api } = await setup({ 'POST /trade/buy': [{ status: 400, data: { detail: '잔액이 부족합니다' } }] })

    await expect(api.tradeApi.buy({} as never)).rejects.toMatchObject({ response: { status: 400 } })

    expect(warn).toHaveBeenCalledWith('[거래 검증 실패] 잔액이 부족합니다')
  })
})
