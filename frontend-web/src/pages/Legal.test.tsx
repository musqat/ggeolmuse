import { describe, it, expect } from 'vitest'
import { render, screen } from '@testing-library/react'
import { Privacy, Terms } from './Legal'

describe('약관 · 처리방침', () => {
  it('이용약관은 모의투자 · 투자 권유 아님 · 운영 시간을 적는다', () => {
    render(<Terms />)

    expect(screen.getByRole('heading', { level: 1, name: '이용약관' })).toBeInTheDocument()
    expect(screen.getByText(/실제 주문 · 입출금은 없습니다/)).toBeInTheDocument()
    expect(screen.getByText(/투자 권유가 아닙니다/)).toHaveTextContent('AI 대화의 답은')
    expect(screen.getByText(/AI 대화의 답은 사실과 다를 수 있습니다/)).toBeInTheDocument()
  })

  it('처리방침은 모으는 항목 · 보관 기간 · 맡기는 곳을 적는다', () => {
    render(<Privacy />)

    expect(screen.getByRole('heading', { level: 1, name: '개인정보 처리방침' })).toBeInTheDocument()
    expect(screen.getByText(/이메일 · 닉네임/)).toBeInTheDocument()
    expect(screen.getByText(/7일/)).toBeInTheDocument()
    expect(screen.getByText(/서울 리전/)).toBeInTheDocument()
  })

  it('처리방침은 AI 대화의 보관 기간과 외부 모델 전송을 적는다', () => {
    render(<Privacy />)

    expect(screen.getByText(/AI 대화는 서버에서 5시간 뒤 지워지고/)).toBeInTheDocument()
    expect(screen.getByText(/미국 OpenAI 로 보내고/)).toHaveTextContent('가입 정보와 계좌 기록은 보내지 않지만')
  })
})
