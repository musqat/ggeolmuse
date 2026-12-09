import { describe, it, expect, vi, beforeEach } from 'vitest'
import { act, renderHook } from '@testing-library/react'
import { AxiosError, AxiosHeaders } from 'axios'
import { aiChatApi } from '../../services/aiChatApi'
import { useRecommendDialog } from './useRecommendDialog'

vi.mock('../../services/aiChatApi', () => ({
  aiChatApi: { recommendStart: vi.fn(), recommendReply: vi.fn() },
}))

const start = vi.mocked(aiChatApi.recommendStart)
const reply = vi.mocked(aiChatApi.recommendReply)
const ASK_START = '어떤 전략을 돌려 볼까요?'
const ASK_SYMBOL = '어떤 종목으로 해 볼까요? (예: 애플, AAPL)'

const opened = (id: string, remaining = 5) =>
  ({ data: { dialog_id: id, ask: ASK_START, remaining } }) as never

const step = (over: Record<string, unknown>) =>
  ({
    data: {
      dialog_id: 'd1', ask: null, mode: null, symbols: [], start_date: null, end_date: null, amount: null,
      note: null, rejected: null, remaining: 5, ...over,
    },
  }) as never

function notFound() {
  const config = { headers: new AxiosHeaders() }
  return new AxiosError('Request failed', 'ERR_BAD_REQUEST', config, null, {
    status: 404, statusText: '', headers: {}, config, data: { errorCode: 'DIALOG_NOT_FOUND', message: '끝남' },
  })
}

function setup() {
  const onRemaining = vi.fn()
  const onError = vi.fn()
  const view = renderHook(() => useRecommendDialog({ onRemaining, onError }))
  return { ...view, onRemaining, onError }
}

beforeEach(() => {
  vi.resetAllMocks()
})

describe('useRecommendDialog', () => {
  it('열면 서버의 첫 물음을 AI 말로 보이고 남은 횟수를 알린다', async () => {
    start.mockResolvedValue(opened('d1'))
    const { result, onRemaining } = setup()

    await act(() => result.current.open('AAPL'))

    expect(start).toHaveBeenCalledWith('AAPL')
    expect(result.current.turns).toEqual([{ role: 'ai', text: ASK_START }])
    expect(onRemaining).toHaveBeenCalledWith(5)
  })

  it('되물음이면 그 문구만 보이고 설정은 없다', async () => {
    start.mockResolvedValue(opened('d1'))
    reply.mockResolvedValue(step({ ask: ASK_SYMBOL }))
    const { result } = setup()
    await act(() => result.current.open())

    await act(() => result.current.send('많이 떨어졌을 때 사면?'))

    expect(reply).toHaveBeenCalledWith('d1', '많이 떨어졌을 때 사면?')
    expect(result.current.turns.slice(1)).toEqual([
      { role: 'user', text: '많이 떨어졌을 때 사면?' },
      { role: 'ai', text: ASK_SYMBOL },
    ])
  })

  it('조건을 다 채우면 설정 줄과 돌려 볼 설정을 보이고, 다음 말은 새 대화로 보낸다', async () => {
    start.mockResolvedValueOnce(opened('d1')).mockResolvedValueOnce(opened('d2', 4))
    reply.mockResolvedValueOnce(step({ mode: 'CONDITIONAL_PURCHASE', symbols: ['TSLA'], remaining: 4 }))
    reply.mockResolvedValueOnce(step({ dialog_id: 'd2', ask: ASK_SYMBOL, remaining: 4 }))
    const { result, onRemaining } = setup()
    await act(() => result.current.open())

    await act(() => result.current.send('테슬라'))

    const done = result.current.turns[2]
    expect(done.lines).toContain('모드: 조건부')
    expect(done.settings).toMatchObject({ mode: 'conditional', symbol: 'TSLA' })
    expect(onRemaining).toHaveBeenLastCalledWith(4)

    await act(() => result.current.send('적립식도'))

    expect(start).toHaveBeenCalledTimes(2)
    expect(reply).toHaveBeenLastCalledWith('d2', '적립식도')
  })

  it('대화가 끝났다고 하면 새 대화를 열어 같은 말을 한 번 다시 보낸다', async () => {
    start.mockResolvedValueOnce(opened('d1')).mockResolvedValueOnce(opened('d2'))
    reply.mockRejectedValueOnce(notFound()).mockResolvedValueOnce(step({ dialog_id: 'd2', ask: ASK_SYMBOL }))
    const { result, onError } = setup()
    await act(() => result.current.open())

    await act(() => result.current.send('조건부로'))

    expect(reply).toHaveBeenNthCalledWith(2, 'd2', '조건부로')
    expect(result.current.turns.at(-1)).toEqual({ role: 'ai', text: ASK_SYMBOL })
    expect(onError).not.toHaveBeenCalled()
  })

  it('거절이면 안내를 보이고 다음 말은 새 대화로 보낸다', async () => {
    start.mockResolvedValueOnce(opened('d1')).mockResolvedValueOnce(opened('d2'))
    reply.mockResolvedValueOnce(step({ rejected: '백테스트로 돌려 볼 전략을 말해 주세요.' }))
    reply.mockResolvedValueOnce(step({ dialog_id: 'd2', ask: ASK_SYMBOL }))
    const { result } = setup()
    await act(() => result.current.open())

    await act(() => result.current.send('날씨'))
    expect(result.current.turns.at(-1)).toEqual({ role: 'ai', text: '백테스트로 돌려 볼 전략을 말해 주세요.' })

    await act(() => result.current.send('적립식'))
    expect(reply).toHaveBeenLastCalledWith('d2', '적립식')
  })

  it('다른 오류는 알리고 대화는 그대로 둔다', async () => {
    start.mockResolvedValue(opened('d1'))
    const failure = new Error('down')
    reply.mockRejectedValueOnce(failure).mockResolvedValueOnce(step({ ask: ASK_SYMBOL }))
    const { result, onError } = setup()
    await act(() => result.current.open())

    await act(() => result.current.send('조건부'))
    expect(onError).toHaveBeenCalledWith(failure)

    await act(() => result.current.send('조건부'))
    expect(start).toHaveBeenCalledTimes(1)
    expect(reply).toHaveBeenLastCalledWith('d1', '조건부')
  })
})
