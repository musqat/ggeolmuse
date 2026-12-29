import { describe, it, expect, vi, beforeEach } from 'vitest'
import { render, screen, act, fireEvent, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { AxiosError, AxiosHeaders } from 'axios'
import AiChatModal from './AiChatModal'
import { AiChatProvider } from '../../contexts/AiChatContext'
import { useAiChat } from '../../hooks/useAiChat'
import { aiChatApi } from '../../services/aiChatApi'

const auth = vi.hoisted(() => ({ isAuthenticated: true, isLoading: false }))

vi.mock('../../services/aiChatApi', () => ({
  aiChatApi: { startConversation: vi.fn(), ask: vi.fn(), quota: vi.fn(), recommendStart: vi.fn(), recommendReply: vi.fn() },
}))
vi.mock('../../hooks/useAuth', () => ({ useAuth: () => auth }))

const startConversation = vi.mocked(aiChatApi.startConversation)
const ask = vi.mocked(aiChatApi.ask)
const quota = vi.mocked(aiChatApi.quota)
const recommendStart = vi.mocked(aiChatApi.recommendStart)
const recommendReply = vi.mocked(aiChatApi.recommendReply)
const runSettings = vi.fn()

const SYMBOL_INPUT = '종목 코드를 입력해주세요 (예: AAPL)'
const QUESTION_INPUT = '예: RSI 어때? · 1년 추이는? · 배당은?'
const HOUR = 60 * 60 * 1000

// jsdom 에 없는 scrollTo
Element.prototype.scrollTo = vi.fn()

function apiError(status: number, data: unknown) {
  const config = { headers: new AxiosHeaders() }
  return new AxiosError('Request failed', 'ERR_BAD_RESPONSE', config, null, {
    status, statusText: '', headers: {}, config, data,
  })
}

function started(symbol: string, name: string, remaining = 5, card: unknown = null) {
  return { data: { conversation_id: `c-${symbol}`, symbol, name, remaining, card } } as never
}

function answered(answer: string, remaining: number) {
  return { data: { answer, remaining, conversation_id: 'c-AAPL', symbol: 'AAPL', rejected: null } } as never
}

// 차트의 "AI 분석" 버튼 자리
function Opener() {
  const { openChat } = useAiChat()
  return (
    <>
      <button onClick={() => openChat()}>채팅 열기</button>
      <button onClick={() => openChat('TSLA')}>TSLA 분석</button>
    </>
  )
}

function tree() {
  return (
    <AiChatProvider>
      <Opener />
      <AiChatModal onRequireLogin={vi.fn()} onRunSettings={runSettings} />
    </AiChatProvider>
  )
}

function renderModal() {
  return render(tree())
}

async function openAndStart() {
  const view = renderModal()
  await userEvent.click(screen.getByRole('button', { name: '채팅 열기' }))
  await userEvent.click(screen.getByRole('button', { name: '주식 검색' }))
  await userEvent.type(screen.getByPlaceholderText(SYMBOL_INPUT), 'aapl{Enter}')
  return view
}

beforeEach(() => {
  localStorage.clear()
  // 구현까지 비움(실패한 테스트가 남긴 mockResolvedValueOnce 가 다음 테스트로 새지 않게)
  vi.resetAllMocks()
  auth.isAuthenticated = true
  auth.isLoading = false
  quota.mockResolvedValue({ data: { remaining: 5 } } as never)
})

describe('AiChatModal', () => {
  it('한글을 조합하는 중의 Enter 는 보내지 않고, 조합이 끝난 Enter 에 보낸다', async () => {
    startConversation.mockResolvedValue(started('AAPL', 'Apple'))
    ask.mockResolvedValue(answered('답', 4))
    await openAndStart()
    const input = await screen.findByPlaceholderText(QUESTION_INPUT)
    fireEvent.change(input, { target: { value: '배당은' } })

    fireEvent.keyDown(input, { key: 'Enter', isComposing: true })
    expect(ask).not.toHaveBeenCalled()

    fireEvent.keyDown(input, { key: 'Enter' })
    expect(ask).toHaveBeenCalledWith('c-AAPL', '배당은')
    expect(await screen.findByText('답')).toBeInTheDocument()
  })

  it('답 · 오류를 화면 읽기 프로그램이 읽는 칸 안에 보인다', async () => {
    startConversation.mockResolvedValue(started('AAPL', 'Apple'))
    ask.mockResolvedValueOnce(answered('배당은 분기마다 있습니다', 4)).mockRejectedValueOnce(apiError(500, {}))
    await openAndStart()
    const log = screen.getByRole('log', { name: '대화 내용' })
    expect(log).toHaveAttribute('aria-live', 'polite')

    await userEvent.type(await screen.findByPlaceholderText(QUESTION_INPUT), '배당은?{Enter}')
    expect(await within(log).findByText('배당은 분기마다 있습니다')).toBeInTheDocument()

    await userEvent.type(screen.getByPlaceholderText(QUESTION_INPUT), '또?{Enter}')
    expect(await within(log).findByText('분석 요청에 실패했습니다. 잠시 후 다시 시도해주세요.')).toBeInTheDocument()
  })

  it('오류 코드 없는 429(게이트웨이 요청 제한)는 하루 한도가 아니라 잠시 뒤 다시 보내라고 알린다', async () => {
    startConversation.mockResolvedValue(started('AAPL', 'Apple'))
    ask
      .mockRejectedValueOnce(apiError(429, ''))
      .mockRejectedValueOnce(apiError(429, { errorCode: 'QUOTA_EXCEEDED', detail: '오늘 사용 한도를 초과했습니다.' }))
    await openAndStart()

    await userEvent.type(await screen.findByPlaceholderText(QUESTION_INPUT), '배당은?{Enter}')
    expect(await screen.findByText('요청이 많습니다. 잠시 뒤 다시 시도해 주세요.')).toBeInTheDocument()

    await userEvent.type(screen.getByPlaceholderText(QUESTION_INPUT), '또?{Enter}')
    expect(await screen.findByText('오늘 사용 한도를 초과했습니다.')).toBeInTheDocument()
  })

  describe('백테스트 추천', () => {
    const RECOMMEND_INPUT = '예: 애플을 5년 동안 매달 100만 원씩 샀다면?'
    const ASK_START = '어떤 전략을 돌려 볼까요?'
    const ASK_SYMBOL = '어떤 종목으로 해 볼까요? (예: 애플, AAPL)'
    const step = (over: Record<string, unknown>) => ({ data: {
      dialog_id: 'd1', ask: null, mode: null, symbols: [], start_date: null, end_date: null, amount: null,
      note: null, rejected: null, remaining: 5, ...over,
    } }) as never

    async function openRecommend() {
      recommendStart.mockResolvedValue({ data: { dialog_id: 'd1', ask: ASK_START, remaining: 5 } } as never)
      renderModal()
      await userEvent.click(screen.getByRole('button', { name: '채팅 열기' }))
      await userEvent.click(screen.getByRole('button', { name: '백테스트 추천' }))
    }

    it('추천을 고르면 대화를 열어 첫 물음과 기능 개선 안내를 보인다', async () => {
      await openRecommend()

      expect(recommendStart).toHaveBeenCalledWith(undefined)
      expect(await screen.findByText(ASK_START)).toBeInTheDocument()
      expect(screen.getByText('요청은 기능 개선에 쓰여요')).toBeInTheDocument()
      expect(screen.getByRole('textbox', { name: '추천 요청' })).toBeInTheDocument()
    })

    it('빠진 종목을 되묻고, 답하면 채운 설정 · 기본값 · 안 되는 부분을 보이고 이 설정으로 돌려 보기로 넘긴다', async () => {
      recommendReply
        .mockResolvedValueOnce(step({ ask: ASK_SYMBOL }))
        .mockResolvedValueOnce(step({ mode: 'DCA', symbols: ['AAPL'], amount: 1000000,
          note: '분기 리밸런싱은 없어 적립식으로 채웠어요', remaining: 4 }))
      await openRecommend()
      await screen.findByText(ASK_START)

      await userEvent.type(screen.getByPlaceholderText(RECOMMEND_INPUT), '매달 100만 원씩 사 모으면?{Enter}')
      expect(await screen.findByText(ASK_SYMBOL)).toBeInTheDocument()
      expect(screen.queryByRole('button', { name: '이 설정으로 돌려 보기' })).toBeNull()
      expect(screen.getByText('오늘 남은 횟수: 5회')).toBeInTheDocument()

      await userEvent.type(screen.getByPlaceholderText(RECOMMEND_INPUT), '애플{Enter}')

      expect(recommendReply).toHaveBeenLastCalledWith('d1', '애플')
      expect(await screen.findByText('모드: 적립식')).toBeInTheDocument()
      expect(screen.getByText('기간: 최근 1년 (기본값)')).toBeInTheDocument()
      expect(screen.getByText('분기 리밸런싱은 없어 적립식으로 채웠어요')).toBeInTheDocument()
      expect(screen.getByText('오늘 남은 횟수: 4회')).toBeInTheDocument()

      await userEvent.click(screen.getByRole('button', { name: '이 설정으로 돌려 보기' }))

      expect(runSettings).toHaveBeenCalledWith(expect.objectContaining({ mode: 'dca', symbol: 'AAPL' }))
    })

    it('백테스트 요청 없이 끝나면 안내만 보이고 돌려 보기 단추가 없다', async () => {
      recommendReply.mockResolvedValue(step({ rejected: '백테스트로 돌려 볼 전략을 말해 주세요.' }))
      await openRecommend()
      await screen.findByText(ASK_START)

      await userEvent.type(screen.getByPlaceholderText(RECOMMEND_INPUT), '날씨 어때?{Enter}')

      expect(await screen.findByText('백테스트로 돌려 볼 전략을 말해 주세요.')).toBeInTheDocument()
      expect(screen.queryByRole('button', { name: '이 설정으로 돌려 보기' })).toBeNull()
    })

    it('추천 요청이 실패하면 그 요청을 입력 칸으로 되돌린다', async () => {
      recommendStart.mockResolvedValue({ data: { dialog_id: 'd', ask: '무엇을 살까요?', remaining: 5 } } as never)
      recommendReply.mockRejectedValue(apiError(503, { errorCode: 'MODEL_UNAVAILABLE', detail: '잠시 뒤 다시' }))
      renderModal()
      await userEvent.click(screen.getByRole('button', { name: '채팅 열기' }))
      await userEvent.click(screen.getByRole('button', { name: /추천/ }))
      await screen.findByText('무엇을 살까요?')
      const input = screen.getByRole('textbox', { name: '추천 요청' })

      await userEvent.type(input, 'AAPL 매달 100만원{Enter}')

      expect(await screen.findByText('잠시 뒤 다시')).toBeInTheDocument()
      expect(input).toHaveValue('AAPL 매달 100만원')
      expect(screen.queryByText('AAPL 매달 100만원')).toBeNull()
    })

    it('추천 화면에서 차트 버튼을 누르면 추천을 닫고 그 종목 대화를 보인다', async () => {
      startConversation.mockResolvedValue(started('TSLA', 'Tesla'))
      recommendStart.mockResolvedValue({ data: { dialog_id: 'd1', ask: '어떤 방식으로 살까요?', remaining: 5 } } as never)
      renderModal()
      await userEvent.click(screen.getByRole('button', { name: '채팅 열기' }))
      await userEvent.click(screen.getByRole('button', { name: '백테스트 추천' }))
      expect(await screen.findByText('어떤 방식으로 살까요?')).toBeInTheDocument()

      await userEvent.click(screen.getByRole('button', { name: 'TSLA 분석', hidden: true }))

      expect(await screen.findByPlaceholderText(QUESTION_INPUT)).toBeInTheDocument()
      expect(screen.queryByText('어떤 방식으로 살까요?')).toBeNull()
    })

    it('추천 답을 기다리는 중에 차트 버튼을 누르면 답이 온 뒤 그 종목 대화를 연다', async () => {
      startConversation.mockResolvedValue(started('TSLA', 'Tesla'))
      let release!: (value: never) => void
      recommendStart.mockReturnValue(new Promise((resolve) => { release = resolve }) as never)
      renderModal()
      await userEvent.click(screen.getByRole('button', { name: '채팅 열기' }))
      await userEvent.click(screen.getByRole('button', { name: '백테스트 추천' }))
      await userEvent.click(screen.getByRole('button', { name: 'TSLA 분석', hidden: true }))
      expect(startConversation).not.toHaveBeenCalled()

      await act(async () => release({ data: { dialog_id: 'd1', ask: '어떤 방식으로 살까요?', remaining: 5 } } as never))

      expect(await screen.findByPlaceholderText(QUESTION_INPUT)).toBeInTheDocument()
      expect(startConversation).toHaveBeenCalledWith('TSLA')
    })

    it('처음으로 돌아가 주식 검색을 고를 수 있다', async () => {
      await openRecommend()

      await userEvent.click(screen.getByRole('button', { name: '처음으로' }))

      expect(screen.getByRole('button', { name: '주식 검색' })).toBeInTheDocument()
    })
  })

  it('처음에는 입력 칸 대신 주식 검색 · 백테스트 추천 버튼을 보인다', async () => {
    renderModal()
    await userEvent.click(screen.getByRole('button', { name: '채팅 열기' }))

    expect(screen.queryByRole('textbox')).toBeNull()
    expect(screen.getByRole('button', { name: '백테스트 추천' })).toBeEnabled()

    await userEvent.click(screen.getByRole('button', { name: '주식 검색' }))

    expect(screen.getByText('어떤 주식이 궁금하세요?')).toBeInTheDocument()
    expect(screen.getByRole('textbox', { name: '종목 코드' })).toHaveFocus()
  })

  it('AI 대화 상자로 열려 첫 버튼에 포커스, Esc 로 닫으면 연 단추로 포커스 복귀', async () => {
    renderModal()
    await userEvent.click(screen.getByRole('button', { name: '채팅 열기' }))

    expect(screen.getByRole('dialog', { name: 'AI 대화' })).toHaveAttribute('aria-modal', 'true')
    expect(screen.getByRole('button', { name: '주식 검색' })).toHaveFocus()
    await userEvent.keyboard('{Escape}')

    expect(screen.queryByRole('dialog')).toBeNull()
    expect(screen.getByRole('button', { name: '채팅 열기' })).toHaveFocus()
  })

  it('대화 기록 안내가 서버 보관(5시간)과 브라우저 보관을 함께 알린다', async () => {
    startConversation.mockResolvedValueOnce(started('AAPL', 'Apple Inc.'))
    await openAndStart()

    expect(await screen.findByText(/서버에 5시간/)).toBeInTheDocument()
    expect(screen.queryByText(/이 브라우저에만/)).not.toBeInTheDocument()
  })

  it('종목을 입력하면 대화를 시작하고 남은 횟수를 보인다', async () => {
    startConversation.mockResolvedValueOnce(started('AAPL', 'Apple Inc.'))
    await openAndStart()

    expect(await screen.findByText('AAPL · Apple Inc.')).toBeInTheDocument()
    expect(startConversation).toHaveBeenCalledWith('aapl')
    expect(screen.getByText('오늘 남은 횟수: 5회')).toBeInTheDocument()
    expect(screen.getByPlaceholderText(QUESTION_INPUT)).toBeInTheDocument()
  })

  it('종목 대화를 열면 한도를 쓰지 않고 데이터 카드를 보인다', async () => {
    const card = { price: 354.05, change_1y: 18.24, low_52w: 241, high_52w: 362.5, dividend_yield: 0.43 }
    startConversation.mockResolvedValueOnce(started('AAPL', 'Apple Inc.', 5, card))
    await openAndStart()

    expect(await screen.findByText('현재가 $354.05 · 1년 +18.2% · 52주 $241.00 ~ $362.50 · 배당 수익률 0.4%')).toBeInTheDocument()
    expect(screen.getByText('오늘 남은 횟수: 5회')).toBeInTheDocument()
    expect(ask).not.toHaveBeenCalled()
  })

  it('데이터 카드에서 이 종목으로 전략 돌려 보기를 누르면 그 종목으로 추천 대화를 연다', async () => {
    const card = { price: 354.05, change_1y: null, low_52w: null, high_52w: null, dividend_yield: null }
    startConversation.mockResolvedValueOnce(started('AAPL', 'Apple Inc.', 5, card))
    recommendStart.mockResolvedValue({ data: { dialog_id: 'd1', ask: '어떤 전략을 돌려 볼까요?', remaining: 5 } } as never)
    await openAndStart()

    await userEvent.click(await screen.findByRole('button', { name: '이 종목으로 전략 돌려 보기' }))

    expect(recommendStart).toHaveBeenCalledWith('AAPL')
    expect(await screen.findByText('어떤 전략을 돌려 볼까요?')).toBeInTheDocument()
    expect(screen.getByRole('textbox', { name: '추천 요청' })).toBeInTheDocument()
  })

  it('없는 종목이면 입력 단계 그대로 서버 문구를 보인다', async () => {
    startConversation.mockRejectedValueOnce(
      apiError(404, { errorCode: 'SYMBOL_NOT_FOUND', detail: '종목을 찾을 수 없습니다. 종목 코드로 입력해 주세요 (예: AAPL).' })
    )
    await openAndStart()

    expect(await screen.findByText('종목을 찾을 수 없습니다. 종목 코드로 입력해 주세요 (예: AAPL).')).toBeInTheDocument()
    expect(screen.getByPlaceholderText(SYMBOL_INPUT)).toBeInTheDocument()
  })

  it('질문하면 답과 남은 횟수를 보인다', async () => {
    startConversation.mockResolvedValueOnce(started('AAPL', 'Apple Inc.'))
    ask.mockResolvedValueOnce(answered('RSI 는 **중립**입니다.', 4))
    await openAndStart()

    await userEvent.type(await screen.findByRole('textbox', { name: '질문' }), 'RSI 어때?{Enter}')

    expect(await screen.findByText('중립')).toBeInTheDocument()
    expect(ask).toHaveBeenCalledWith('c-AAPL', 'RSI 어때?')
    expect(screen.getByText('오늘 남은 횟수: 4회')).toBeInTheDocument()
  })

  it('답을 못 받은 질문은 대화에서 빼고 입력 칸으로 되돌린다', async () => {
    startConversation.mockResolvedValue(started('AAPL', 'Apple'))
    ask.mockRejectedValue(apiError(503, { errorCode: 'MODEL_UNAVAILABLE', detail: '잠시 뒤 다시' }))
    await openAndStart()
    const input = await screen.findByPlaceholderText(QUESTION_INPUT)

    await userEvent.type(input, 'RSI 어때?{Enter}')

    expect(await screen.findByText('잠시 뒤 다시')).toBeInTheDocument()
    expect(input).toHaveValue('RSI 어때?')
    expect(screen.queryByText('RSI 어때?')).toBeNull()
    expect(localStorage.getItem('ggeolmuse_ai_chat')).not.toContain('RSI')
  })

  it('답을 기다리는 중에 로그인이 풀린 뒤 실패하면 질문을 입력 칸에 남기지 않는다', async () => {
    startConversation.mockResolvedValue(started('AAPL', 'Apple'))
    let fail!: (error: unknown) => void
    ask.mockReturnValue(new Promise((_, reject) => { fail = reject }) as never)
    const view = await openAndStart()
    await userEvent.type(await screen.findByPlaceholderText(QUESTION_INPUT), '배당은?{Enter}')
    auth.isAuthenticated = false
    view.rerender(tree())
    await act(async () => fail(new Error('늦음')))
    auth.isAuthenticated = true
    view.rerender(tree())

    await userEvent.click(screen.getByRole('button', { name: '주식 검색' }))

    expect(screen.getByPlaceholderText(SYMBOL_INPUT)).toHaveValue('')
  })

  it('오늘 횟수를 다 쓰면 질문 칸을 잠그고, 다시 열 때 남은 횟수를 다시 묻는다', async () => {
    startConversation.mockResolvedValue(started('AAPL', 'Apple', 0))
    quota.mockResolvedValue({ data: { remaining: 0 } } as never)
    await openAndStart()

    expect(await screen.findByPlaceholderText('오늘 횟수를 다 썼습니다')).toBeDisabled()
    expect(screen.getByRole('button', { name: '보내기' })).toBeDisabled()

    await userEvent.keyboard('{Escape}')
    quota.mockResolvedValue({ data: { remaining: 5 } } as never)
    await userEvent.click(screen.getByRole('button', { name: '채팅 열기' }))

    expect(await screen.findByPlaceholderText(QUESTION_INPUT)).toBeEnabled()
  })

  it('대화가 만료되면 종목 입력으로 돌아간다', async () => {
    startConversation.mockResolvedValueOnce(started('AAPL', 'Apple Inc.'))
    ask.mockRejectedValueOnce(
      apiError(404, { errorCode: 'CONVERSATION_NOT_FOUND', detail: '대화가 만료되었습니다. 종목을 다시 입력해 주세요.' })
    )
    await openAndStart()

    await userEvent.type(await screen.findByPlaceholderText(QUESTION_INPUT), 'RSI 어때?{Enter}')

    expect(await screen.findByText('대화가 만료되었습니다. 종목을 다시 입력해 주세요.')).toBeInTheDocument()
    expect(screen.getByPlaceholderText(SYMBOL_INPUT)).toBeInTheDocument()
  })

  it('이유 코드 없는 503 은 지금 환경에서 쓸 수 없다고 보인다', async () => {
    startConversation.mockRejectedValueOnce(apiError(503, { error: '서비스 사용 불가' }))
    await openAndStart()

    expect(await screen.findByText('AI 분석 기능은 현재 환경에서 사용할 수 없습니다.')).toBeInTheDocument()
  })

  it('종목 바꾸기를 누르면 종목 입력으로 돌아간다', async () => {
    startConversation.mockResolvedValueOnce(started('AAPL', 'Apple Inc.'))
    await openAndStart()

    await userEvent.click(await screen.findByRole('button', { name: '종목 바꾸기' }))

    expect(screen.getByPlaceholderText(SYMBOL_INPUT)).toBeInTheDocument()
    expect(localStorage.getItem('ggeolmuse_ai_chat')).toBeNull()
  })

  it('저장된 대화가 있으면 새로고침 뒤에도 그 종목 대화로 연다', async () => {
    localStorage.setItem('ggeolmuse_ai_chat', JSON.stringify({
      conversationId: 'c-AAPL', symbol: 'AAPL', name: 'Apple Inc.', turns: [{ role: 'ai', text: '이전 답' }],
      updatedAt: Date.now() - HOUR,
    }))
    renderModal()

    await userEvent.click(screen.getByRole('button', { name: '채팅 열기' }))

    expect(screen.getByText('AAPL · Apple Inc.')).toBeInTheDocument()
    expect(screen.getByText('이전 답')).toBeInTheDocument()
    expect(startConversation).not.toHaveBeenCalled()
  })

  it('5시간이 지난 대화는 처음 버튼부터 다시 보인다', async () => {
    localStorage.setItem('ggeolmuse_ai_chat', JSON.stringify({
      conversationId: 'c-AAPL', symbol: 'AAPL', name: 'Apple Inc.', turns: [{ role: 'ai', text: '이전 답' }],
      updatedAt: Date.now() - 6 * HOUR,
    }))
    renderModal()

    await userEvent.click(screen.getByRole('button', { name: '채팅 열기' }))

    expect(screen.getByRole('button', { name: '주식 검색' })).toBeInTheDocument()
    expect(screen.queryByText('이전 답')).not.toBeInTheDocument()
  })

  it('같은 종목 대화가 열려 있으면 차트 버튼이 새 대화를 만들지 않는다', async () => {
    localStorage.setItem('ggeolmuse_ai_chat', JSON.stringify({
      conversationId: 'c-TSLA', symbol: 'TSLA', name: 'Tesla, Inc.', turns: [], updatedAt: Date.now(),
    }))
    renderModal()

    await userEvent.click(screen.getByRole('button', { name: 'TSLA 분석' }))

    expect(screen.getByText('TSLA · Tesla, Inc.')).toBeInTheDocument()
    expect(startConversation).not.toHaveBeenCalled()
  })

  it('차트 버튼으로 열면 질문 없이 그 종목 대화를 시작한다', async () => {
    startConversation.mockResolvedValueOnce(started('TSLA', 'Tesla, Inc.'))
    renderModal()

    await userEvent.click(screen.getByRole('button', { name: 'TSLA 분석' }))

    expect(await screen.findByText('TSLA · Tesla, Inc.')).toBeInTheDocument()
    expect(startConversation).toHaveBeenCalledWith('TSLA')
    expect(ask).not.toHaveBeenCalled()
  })

  it('서버 오류로 로그인을 확인하지 못했으면(토큰은 남음) 대화 기록을 남기고, 다시 로그인되면 이어 보인다', async () => {
    startConversation.mockResolvedValueOnce(started('AAPL', 'Apple Inc.'))
    const view = await openAndStart()
    await screen.findByText('AAPL · Apple Inc.')

    localStorage.setItem('accessToken', 'kept')
    auth.isAuthenticated = false
    view.rerender(tree())
    expect(await screen.findByText('로그인하면 AI 대화를 써 볼 수 있어요.')).toBeInTheDocument()
    expect(localStorage.getItem('ggeolmuse_ai_chat')).not.toBeNull()

    auth.isAuthenticated = true
    view.rerender(tree())
    expect(await screen.findByText('AAPL · Apple Inc.')).toBeInTheDocument()
  })

  it('토큰이 남은 동안 다른 사용자가 로그인해 기록이 지워졌으면 앞 대화를 보이지 않는다', async () => {
    startConversation.mockResolvedValueOnce(started('AAPL', 'Apple Inc.'))
    const view = await openAndStart()
    await screen.findByText('AAPL · Apple Inc.')
    localStorage.setItem('accessToken', 'kept')
    auth.isAuthenticated = false
    view.rerender(tree())

    localStorage.removeItem('ggeolmuse_ai_chat')
    auth.isAuthenticated = true
    view.rerender(tree())

    expect(screen.queryByText('AAPL · Apple Inc.')).toBeNull()
  })

  it('답을 기다리는 동안에도 입력 칸에 포커스가 남고, Enter 를 눌러도 또 보내지 않는다', async () => {
    startConversation.mockResolvedValueOnce(started('AAPL', 'Apple Inc.'))
    await openAndStart()
    await screen.findByText('AAPL · Apple Inc.')
    ask.mockReturnValueOnce(new Promise(() => {}))
    const input = screen.getByRole('textbox')
    await userEvent.type(input, '배당은?{Enter}')

    expect(input).toHaveFocus()
    expect(input).not.toBeDisabled()
    await userEvent.keyboard('{Enter}')
    expect(ask).toHaveBeenCalledOnce()
  })

  it('로그인이 풀리면 대화 기록을 지운다', async () => {
    startConversation.mockResolvedValueOnce(started('AAPL', 'Apple Inc.'))
    const view = await openAndStart()
    await screen.findByText('AAPL · Apple Inc.')
    expect(localStorage.getItem('ggeolmuse_ai_chat')).not.toBeNull()

    auth.isAuthenticated = false
    view.rerender(tree())

    expect(await screen.findByText('로그인하면 AI 대화를 써 볼 수 있어요.')).toBeInTheDocument()
    expect(localStorage.getItem('ggeolmuse_ai_chat')).toBeNull()
  })

  it('답을 기다리는 중에 로그인이 풀리면 늦게 온 답을 기록하지 않는다', async () => {
    let resolveAnswer!: (value: unknown) => void
    startConversation.mockResolvedValueOnce(started('AAPL', 'Apple Inc.'))
    ask.mockReturnValueOnce(new Promise((resolve) => { resolveAnswer = resolve }) as never)
    const view = await openAndStart()
    await userEvent.type(await screen.findByPlaceholderText(QUESTION_INPUT), 'RSI 어때?{Enter}')

    auth.isAuthenticated = false
    view.rerender(tree())
    await act(async () => { resolveAnswer(answered('늦은 답', 4)) })

    expect(localStorage.getItem('ggeolmuse_ai_chat')).toBeNull()
  })

  it('로그인을 확인하는 동안에는 기록을 지우지 않는다', () => {
    const saved = JSON.stringify({ conversationId: 'c1', symbol: 'AAPL', name: null, turns: [], updatedAt: Date.now() })
    localStorage.setItem('ggeolmuse_ai_chat', saved)
    auth.isAuthenticated = false
    auth.isLoading = true

    renderModal()

    expect(JSON.parse(localStorage.getItem('ggeolmuse_ai_chat')!)).toMatchObject(JSON.parse(saved))
  })

  it('답을 기다리는 중에 차트 버튼을 누르면 답을 보인 뒤 그 종목으로 바꿀 버튼을 띄운다', async () => {
    let resolveAnswer!: (value: unknown) => void
    startConversation
      .mockResolvedValueOnce(started('AAPL', 'Apple Inc.'))
      .mockResolvedValueOnce(started('TSLA', 'Tesla, Inc.'))
    ask.mockReturnValueOnce(new Promise((resolve) => { resolveAnswer = resolve }) as never)
    await openAndStart()
    await userEvent.type(await screen.findByPlaceholderText(QUESTION_INPUT), 'RSI 어때?{Enter}')

    await userEvent.click(screen.getByRole('button', { name: 'TSLA 분석' }))
    expect(screen.getByRole('button', { name: 'TSLA 대화로 바꾸기' })).toBeDisabled()

    await act(async () => { resolveAnswer(answered('첫 답', 4)) })

    expect(await screen.findByText('첫 답')).toBeInTheDocument()
    expect(screen.getByText('AAPL · Apple Inc.')).toBeInTheDocument()
    expect(startConversation).toHaveBeenCalledTimes(1)

    await userEvent.click(screen.getByRole('button', { name: 'TSLA 대화로 바꾸기' }))

    expect(await screen.findByText('TSLA · Tesla, Inc.')).toBeInTheDocument()
    expect(startConversation).toHaveBeenLastCalledWith('TSLA')
    expect(screen.queryByRole('button', { name: 'TSLA 대화로 바꾸기' })).not.toBeInTheDocument()
  })

  it('바꾸기 버튼을 두고 질문을 이어 가면 버튼을 거둔다', async () => {
    let resolveAnswer!: (value: unknown) => void
    startConversation.mockResolvedValueOnce(started('AAPL', 'Apple Inc.'))
    ask
      .mockReturnValueOnce(new Promise((resolve) => { resolveAnswer = resolve }) as never)
      .mockResolvedValueOnce(answered('둘째 답', 3))
    await openAndStart()
    await userEvent.type(await screen.findByPlaceholderText(QUESTION_INPUT), 'RSI 어때?{Enter}')
    await userEvent.click(screen.getByRole('button', { name: 'TSLA 분석' }))
    await act(async () => { resolveAnswer(answered('첫 답', 4)) })

    await userEvent.type(screen.getByPlaceholderText(QUESTION_INPUT), '배당은?{Enter}')

    expect(await screen.findByText('둘째 답')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'TSLA 대화로 바꾸기' })).not.toBeInTheDocument()
  })

  it('대화 중에 차트 버튼으로 다른 종목을 열면 종목을 확인하는 동안 그렇게 보인다', async () => {
    localStorage.setItem('ggeolmuse_ai_chat', JSON.stringify({
      conversationId: 'c-AAPL', symbol: 'AAPL', name: 'Apple Inc.', turns: [], updatedAt: Date.now(),
    }))
    startConversation.mockReturnValueOnce(new Promise(() => {}) as never)
    renderModal()

    await userEvent.click(screen.getByRole('button', { name: 'TSLA 분석' }))

    expect(screen.getByText('종목 확인 중...')).toBeInTheDocument()
    expect(screen.queryByText('분석 중...')).not.toBeInTheDocument()
  })

  it('대화 중에 차트 종목으로 시작하지 못하면 지금 대화를 두고 오류 문구에 그 종목을 넣는다', async () => {
    localStorage.setItem('ggeolmuse_ai_chat', JSON.stringify({
      conversationId: 'c-AAPL', symbol: 'AAPL', name: 'Apple Inc.', turns: [{ role: 'ai', text: '이전 답' }],
      updatedAt: Date.now(),
    }))
    startConversation.mockRejectedValueOnce(
      apiError(404, { errorCode: 'SYMBOL_NOT_FOUND', detail: '종목을 찾을 수 없습니다. 종목 코드로 입력해 주세요 (예: AAPL).' })
    )
    renderModal()

    await userEvent.click(screen.getByRole('button', { name: 'TSLA 분석' }))

    expect(await screen.findByText('TSLA: 종목을 찾을 수 없습니다. 종목 코드로 입력해 주세요 (예: AAPL).')).toBeInTheDocument()
    expect(screen.getByText('AAPL · Apple Inc.')).toBeInTheDocument()
    expect(screen.getByText('이전 답')).toBeInTheDocument()
  })

  it('저장된 대화를 다시 열면 남은 횟수를 서버에 물어 보인다', async () => {
    localStorage.setItem('ggeolmuse_ai_chat', JSON.stringify({
      conversationId: 'c-AAPL', symbol: 'AAPL', name: 'Apple Inc.', turns: [], updatedAt: Date.now(),
    }))
    quota.mockResolvedValueOnce({ data: { remaining: 3 } } as never)
    renderModal()

    await userEvent.click(screen.getByRole('button', { name: '채팅 열기' }))

    expect(await screen.findByText('오늘 남은 횟수: 3회')).toBeInTheDocument()
  })

  it('남은 횟수를 한 번 알면 다시 묻지 않는다', async () => {
    startConversation.mockResolvedValueOnce(started('AAPL', 'Apple Inc.'))
    await openAndStart()
    await screen.findByText('AAPL · Apple Inc.')

    expect(quota).toHaveBeenCalledTimes(1)
  })

  it('늦게 온 남은 횟수 응답은 그 사이 받은 값을 덮지 않는다', async () => {
    let resolveQuota!: (value: unknown) => void
    quota.mockReturnValueOnce(new Promise((resolve) => { resolveQuota = resolve }) as never)
    startConversation.mockResolvedValueOnce(started('AAPL', 'Apple Inc.', 4))
    await openAndStart()
    expect(await screen.findByText('오늘 남은 횟수: 4회')).toBeInTheDocument()

    await act(async () => { resolveQuota({ data: { remaining: 5 } }) })

    expect(screen.getByText('오늘 남은 횟수: 4회')).toBeInTheDocument()
  })

  it('남은 횟수를 묻지 못하면 오류 없이 숨긴다', async () => {
    quota.mockRejectedValueOnce(apiError(503, {}))
    renderModal()

    await userEvent.click(screen.getByRole('button', { name: '채팅 열기' }))
    await act(async () => {})

    expect(quota).toHaveBeenCalledTimes(1)
    expect(screen.queryByText(/오늘 남은 횟수/)).not.toBeInTheDocument()
    expect(screen.queryByText('AI 분석 기능은 현재 환경에서 사용할 수 없습니다.')).not.toBeInTheDocument()
  })

  it('입력칸 길이를 서버 제한에 맞춘다', async () => {
    startConversation.mockResolvedValueOnce(started('AAPL', 'Apple Inc.'))
    renderModal()
    await userEvent.click(screen.getByRole('button', { name: '채팅 열기' }))
    await userEvent.click(screen.getByRole('button', { name: '주식 검색' }))
    expect(screen.getByPlaceholderText(SYMBOL_INPUT)).toHaveAttribute('maxlength', '16')

    await userEvent.type(screen.getByPlaceholderText(SYMBOL_INPUT), 'aapl{Enter}')

    expect(await screen.findByPlaceholderText(QUESTION_INPUT)).toHaveAttribute('maxlength', '500')
  })

  it('입력 검증에 걸리면 서버 문구를 보인다', async () => {
    startConversation.mockRejectedValueOnce(apiError(400, {
      errorCode: 'VALIDATION_ERROR', detail: '입력값 검증에 실패했습니다.', validationErrors: { symbol: 'too long' },
    }))
    await openAndStart()

    expect(await screen.findByText('입력값 검증에 실패했습니다.')).toBeInTheDocument()
  })
})
