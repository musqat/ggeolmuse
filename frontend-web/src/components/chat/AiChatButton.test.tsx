import { describe, it, expect, vi, beforeEach } from 'vitest'
import { render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter, useLocation } from 'react-router-dom'
import { useAuth } from '../../hooks/useAuth'
import { useAiChat } from '../../hooks/useAiChat'
import { AuthModalProvider } from '../../contexts/AuthModalContext'
import AiChatButton from './AiChatButton'

vi.mock('../../hooks/useAuth', () => ({ useAuth: vi.fn() }))
vi.mock('../../hooks/useAiChat', () => ({ useAiChat: vi.fn() }))
// 창이 새로 마운트된 횟수(창 안의 대화 상태가 새로 시작했는지)
const mounts = vi.hoisted(() => ({ count: 0 }))
vi.mock('./AiChatModal', async () => {
  const { useState } = await vi.importActual<typeof import('react')>('react')
  return {
    default: function MockAiChatModal({ onRequireLogin, onRunSettings }: { onRequireLogin: () => void; onRunSettings: (settings: object) => void }) {
      const [mount] = useState(() => ++mounts.count)
      return (
        <>
          <button onClick={onRequireLogin}>로그인 요구</button>
          <button onClick={() => onRunSettings({ v: 1, mode: 'dca' })}>설정 돌려 보기</button>
          <p>{`창 ${mount}`}</p>
        </>
      )
    },
  }
})

// 지금 주소와 넘긴 상태
function Where() {
  const location = useLocation()
  return <p>{`${location.pathname} ${JSON.stringify(location.state)}`}</p>
}

let closeChat: ReturnType<typeof vi.fn>

beforeEach(() => {
  vi.clearAllMocks()
  closeChat = vi.fn()
  vi.mocked(useAiChat).mockReturnValue({ isOpen: true, openChat: vi.fn(), closeChat } as never)
  vi.mocked(useAuth).mockReturnValue({
    login: vi.fn(), signup: vi.fn(), forgotPassword: vi.fn(), loginWithGoogle: vi.fn(), resendVerificationEmail: vi.fn(),
  } as never)
})

describe('AiChatButton', () => {
  it('채팅이 로그인을 요구하면 로그인 창을 열고 회원가입으로 넘어갈 수 있다', async () => {
    const user = userEvent.setup()
    render(
      <MemoryRouter>
        <AuthModalProvider>
          <AiChatButton />
        </AuthModalProvider>
      </MemoryRouter>
    )

    await user.click(await screen.findByRole('button', { name: '로그인 요구' }))
    expect(screen.getByRole('heading', { name: '로그인' })).toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: '회원가입' }))

    expect(await screen.findByLabelText('닉네임')).toBeInTheDocument()
    expect(closeChat).toHaveBeenCalled()
  })

  it('추천 설정으로 돌려 보기를 누르면 창을 닫고 그 설정을 들고 백테스트 화면으로 간다', async () => {
    const user = userEvent.setup()
    render(
      <MemoryRouter initialEntries={['/stocks']}>
        <AuthModalProvider>
          <AiChatButton />
          <Where />
        </AuthModalProvider>
      </MemoryRouter>
    )

    await user.click(await screen.findByRole('button', { name: '설정 돌려 보기' }))

    expect(closeChat).toHaveBeenCalled()
    expect(screen.getByText('/backtest {"settings":{"v":1,"mode":"dca"},"from":"recommend"}')).toBeInTheDocument()
  })

  it('대화 창을 한 번도 열지 않았으면 창(백테스트 설정 코드)을 그리지 않는다', async () => {
    vi.mocked(useAiChat).mockReturnValue({ isOpen: false, openChat: vi.fn(), closeChat } as never)
    render(
      <MemoryRouter>
        <AuthModalProvider>
          <AiChatButton />
        </AuthModalProvider>
      </MemoryRouter>
    )

    expect(screen.getByRole('button', { name: 'AI 대화' })).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: '로그인 요구' })).not.toBeInTheDocument()
  })

  it('로그인한 사용자가 바뀌면 채팅 창을 새로 띄워 앞 사용자의 대화가 화면에 남지 않는다', async () => {
    const auth = { login: vi.fn(), signup: vi.fn(), forgotPassword: vi.fn(), loginWithGoogle: vi.fn(), resendVerificationEmail: vi.fn() }
    const ui = () => (
      <MemoryRouter>
        <AuthModalProvider>
          <AiChatButton />
        </AuthModalProvider>
      </MemoryRouter>
    )
    vi.mocked(useAuth).mockReturnValue({ ...auth, user: { id: 1 } } as never)
    const { rerender } = render(ui())
    const first = (await screen.findByText(/^창 \d+$/)).textContent

    vi.mocked(useAuth).mockReturnValue({ ...auth, user: null } as never)
    rerender(ui())

    await waitFor(() => expect(screen.getByText(/^창 \d+$/).textContent).not.toBe(first))
  })
})
