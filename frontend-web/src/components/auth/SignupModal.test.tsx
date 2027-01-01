import { describe, it, expect, vi, beforeEach } from 'vitest'
import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { AxiosError, type AxiosResponse } from 'axios'
import { useAuth } from '../../hooks/useAuth'
import SignupModal from './SignupModal'

vi.mock('../../hooks/useAuth', () => ({ useAuth: vi.fn() }))

let resendVerificationEmail: ReturnType<typeof vi.fn>
let loginWithGoogle: ReturnType<typeof vi.fn>

function renderModal(onSignup = vi.fn().mockResolvedValue(undefined)) {
  const onClose = vi.fn()
  const onSignupSuccess = vi.fn()
  render(
    <SignupModal onClose={onClose} onSwitchToLogin={vi.fn()} onSignup={onSignup} onSignupSuccess={onSignupSuccess} />
  )
  return { onClose, onSignup, onSignupSuccess }
}

const agree = () => screen.getByRole('checkbox', { name: /이용약관.*개인정보 처리방침.*동의/ })

async function fill(user: ReturnType<typeof userEvent.setup>, password: string, confirm = password, nickname = '새이름') {
  await user.type(screen.getByLabelText('닉네임'), nickname)
  await user.type(screen.getByLabelText('이메일'), 'new@example.local')
  await user.type(screen.getByLabelText('비밀번호'), password)
  await user.type(screen.getByLabelText('비밀번호 확인'), confirm)
}

// 칸을 모두 채우고 동의한 뒤 회원가입을 누름
async function signup(user: ReturnType<typeof userEvent.setup>, password: string, confirm = password, nickname = '새이름') {
  await fill(user, password, confirm, nickname)
  await user.click(agree())
  await user.click(screen.getByRole('button', { name: '회원가입' }))
}

beforeEach(() => {
  vi.clearAllMocks()
  resendVerificationEmail = vi.fn().mockResolvedValue(undefined)
  loginWithGoogle = vi.fn().mockResolvedValue(undefined)
  vi.mocked(useAuth).mockReturnValue({ resendVerificationEmail, loginWithGoogle } as never)
})

describe('SignupModal', () => {
  it('비밀번호 두 칸은 새 비밀번호로 표시한다', () => {
    renderModal()

    expect(screen.getByLabelText('이메일')).toHaveAttribute('autocomplete', 'username')
    expect(screen.getByLabelText('비밀번호')).toHaveAttribute('autocomplete', 'new-password')
    expect(screen.getByLabelText('비밀번호 확인')).toHaveAttribute('autocomplete', 'new-password')
  })

  it('약관 · 처리방침에 동의하기 전에는 이메일 · 구글 어느 쪽으로도 가입하지 않는다', async () => {
    const user = userEvent.setup()
    const { onSignup } = renderModal()

    await user.click(screen.getByRole('button', { name: '구글로 회원가입' }))
    expect(screen.getByText('이용약관과 개인정보 처리방침에 동의해주세요.')).toBeInTheDocument()
    await fill(user, 'abcd123!')
    await user.click(screen.getByRole('button', { name: '회원가입' }))

    expect(screen.getByText('이용약관과 개인정보 처리방침에 동의해주세요.')).toBeInTheDocument()
    expect(loginWithGoogle).not.toHaveBeenCalled()
    expect(onSignup).not.toHaveBeenCalled()
  })

  it('동의하면 구글로 가입하고, 약관 · 처리방침은 쓰던 칸을 둔 채 새 창에서 연다', async () => {
    const user = userEvent.setup()
    renderModal()

    await user.click(agree())
    await user.click(screen.getByRole('button', { name: '구글로 회원가입' }))

    expect(loginWithGoogle).toHaveBeenCalledTimes(1)
    expect(screen.getByRole('link', { name: '이용약관' })).toHaveAttribute('href', '/terms')
    expect(screen.getByRole('link', { name: '개인정보 처리방침' })).toHaveAttribute('target', '_blank')
  })

  it('비밀번호가 다르면 보내지 않고 알린다', async () => {
    const user = userEvent.setup()
    const { onSignup } = renderModal()

    await signup(user, 'abcd1234', 'abcd9999')

    expect(screen.getByText('비밀번호가 일치하지 않습니다.')).toBeInTheDocument()
    expect(onSignup).not.toHaveBeenCalled()
  })

  it.each([['8자보다 짧으면', 'abc12'], ['특수문자가 없으면', 'abcd1234']])('%s 보내지 않고 서버와 같은 규칙을 알린다', async (_, password) => {
    const user = userEvent.setup()
    const { onSignup } = renderModal()

    await signup(user, password)

    expect(screen.getByText('비밀번호는 8 ~ 72자(한글은 한 글자를 3자로 셈)이고 영문, 숫자, 특수문자를 각각 하나 이상 포함해야 합니다.')).toBeInTheDocument()
    expect(onSignup).not.toHaveBeenCalled()
  })

  it('가입하면 창을 닫고 가입한 이메일을 넘긴다', async () => {
    const user = userEvent.setup()
    const { onClose, onSignup, onSignupSuccess } = renderModal()

    await signup(user, 'abcd123!')

    expect(onSignup).toHaveBeenCalledWith('new@example.local', 'abcd123!', '새이름')
    expect(onClose).toHaveBeenCalledTimes(1)
    expect(onSignupSuccess).toHaveBeenCalledWith('new@example.local')
  })

  it('409 면 이미 가입된 이메일이라고 보인다', async () => {
    const user = userEvent.setup()
    renderModal(vi.fn().mockRejectedValue(new AxiosError('fail', 'ERR', undefined, undefined, {
      status: 409, data: {}, statusText: '', headers: {}, config: {},
    } as AxiosResponse)))

    await signup(user, 'abcd123!')

    expect(await screen.findByText('이미 가입된 이메일입니다.')).toBeInTheDocument()
  })

  it.each([['띄어쓰기가 있으면', '투자 자'], ['한 글자면', '새'], ['기호가 있으면', '투자자!']])('닉네임에 %s 보내지 않고 서버와 같은 규칙을 알린다', async (_, nickname) => {
    const user = userEvent.setup()
    const { onSignup } = renderModal()

    await signup(user, 'abcd123!', 'abcd123!', nickname)

    expect(screen.getByText('닉네임은 2 ~ 20자의 영문, 숫자, 한글, _ 만 쓸 수 있습니다.')).toBeInTheDocument()
    expect(onSignup).not.toHaveBeenCalled()
  })

  it('409 에 서버 문구가 있으면 그 문구(닉네임 중복 등)를 보인다', async () => {
    const user = userEvent.setup()
    renderModal(vi.fn().mockRejectedValue(new AxiosError('fail', 'ERR', undefined, undefined, {
      status: 409, data: { detail: '이미 사용 중인 닉네임입니다.' }, statusText: '', headers: {}, config: {},
    } as AxiosResponse)))

    await signup(user, 'abcd123!')

    expect(await screen.findByText('이미 사용 중인 닉네임입니다.')).toBeInTheDocument()
  })

  it('인증 메일을 다시 보내면 보냈다고 보인다', async () => {
    const user = userEvent.setup()
    renderModal()

    await user.click(screen.getByRole('button', { name: '이메일을 못 받으셨나요?' }))
    await user.type(screen.getByRole('textbox', { name: '인증 메일 받을 이메일' }), 'new@example.local')
    await user.click(screen.getByRole('button', { name: '인증 이메일 재전송' }))

    expect(resendVerificationEmail).toHaveBeenCalledWith('new@example.local')
    expect(await screen.findByText('인증이 필요한 계정이면 인증 메일을 다시 보냈습니다. 메일함을 확인해주세요.')).toBeInTheDocument()
  })
})
