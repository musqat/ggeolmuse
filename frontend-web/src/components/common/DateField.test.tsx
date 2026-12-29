import { describe, it, expect, vi, beforeEach, afterEach } from 'vitest'
import { render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { DateField } from './DateField'

// 기대값은 TZ=Asia/Seoul 전제 (vitest.config.ts 에서 고정)
const dayButton = (day: string) =>
  within(screen.getByRole('dialog'))
    .getAllByRole('button')
    .find((b) => b.textContent === day)!

describe('DateField', () => {
  it('값을 2024. 06. 14. 형식으로 보인다', () => {
    render(<DateField value="2024-06-14" onChange={vi.fn()} testId="field" />)

    expect(screen.getByTestId('field')).toHaveTextContent('2024. 06. 14.')
  })

  it('오류가 있는 칸이면 단추에 표시해 실행 단추가 찾아올 수 있다', () => {
    const { rerender } = render(<DateField value="2024-06-14" onChange={vi.fn()} testId="field" invalid />)
    expect(screen.getByTestId('field')).toHaveAttribute('data-bad', 'true')

    rerender(<DateField value="2024-06-14" onChange={vi.fn()} testId="field" />)
    expect(screen.getByTestId('field')).not.toHaveAttribute('data-bad')
  })

  it('값이 비면 안내 문구를 보인다', () => {
    render(<DateField value="" onChange={vi.fn()} testId="field" />)

    expect(screen.getByTestId('field')).toHaveTextContent('날짜 선택')
  })

  it('고른 날을 YYYY-MM-DD 로 넘기고 닫는다. KST 에서 하루 밀리지 않는다', async () => {
    const onChange = vi.fn()
    render(<DateField value="2024-06-14" onChange={onChange} testId="field" />)

    await userEvent.click(screen.getByTestId('field'))
    await userEvent.click(dayButton('20'))

    expect(onChange).toHaveBeenCalledWith('2024-06-20')
    expect(screen.queryByRole('dialog')).toBeNull()
  })

  it('열면 고른 날로, 고르거나 Esc 로 닫으면 연 단추로 포커스를 옮긴다', async () => {
    render(<DateField value="2024-06-14" onChange={vi.fn()} testId="field" />)
    screen.getByTestId('field').focus()

    await userEvent.keyboard('{Enter}')
    expect(dayButton('14')).toHaveFocus()
    await userEvent.keyboard('{Escape}')
    expect(screen.getByTestId('field')).toHaveFocus()

    await userEvent.keyboard('{Enter}')
    await userEvent.keyboard('{ArrowRight}{Enter}')
    expect(screen.queryByRole('dialog')).toBeNull()
    expect(screen.getByTestId('field')).toHaveFocus()
  })

  it('max 뒤 날짜는 고를 수 없다', async () => {
    render(<DateField value="2024-06-14" onChange={vi.fn()} max="2024-06-15" testId="field" />)

    await userEvent.click(screen.getByTestId('field'))

    expect(dayButton('15')).toBeEnabled()
    expect(dayButton('16')).toBeDisabled()
  })

  it('다른 칸을 열면 먼저 연 칸은 닫힌다', async () => {
    render(
      <>
        <DateField value="2024-06-14" onChange={vi.fn()} testId="start" />
        <DateField value="2024-07-01" onChange={vi.fn()} testId="end" />
      </>
    )

    await userEvent.click(screen.getByTestId('start'))
    await userEvent.click(screen.getByTestId('end'))

    expect(screen.getAllByRole('dialog')).toHaveLength(1)
    expect(screen.getByTestId('start')).toHaveAttribute('aria-expanded', 'false')
    expect(screen.getByTestId('end')).toHaveAttribute('aria-expanded', 'true')
  })

  it('Esc 나 바깥을 누르면 닫힌다', async () => {
    render(
      <>
        <DateField value="2024-06-14" onChange={vi.fn()} testId="field" />
        <p>바깥</p>
      </>
    )

    await userEvent.click(screen.getByTestId('field'))
    await userEvent.keyboard('{Escape}')
    expect(screen.queryByRole('dialog')).toBeNull()

    await userEvent.click(screen.getByTestId('field'))
    await userEvent.click(screen.getByText('바깥'))
    expect(screen.queryByRole('dialog')).toBeNull()
  })
})

describe('DateField 모양 · 이름', () => {
  it('기본은 테두리 칸이고 inline 이면 테두리 없는 밑줄 칸이다', () => {
    render(
      <>
        <DateField value="2024-06-14" onChange={vi.fn()} testId="box" />
        <DateField value="2024-06-14" onChange={vi.fn()} variant="inline" testId="inline" />
      </>
    )

    expect(screen.getByTestId('box')).toHaveClass('border-line-strong')
    expect(screen.getByTestId('box')).not.toHaveClass('input-inline')
    expect(screen.getByTestId('inline')).toHaveClass('input-inline')
    expect(screen.getByTestId('inline')).not.toHaveClass('border-line-strong')
    expect(screen.getByTestId('inline')).toHaveTextContent('2024. 06. 14.')
  })

  it('label 을 주면 단추 이름이 칸 이름 + 날짜다', () => {
    render(<DateField value="2024-06-14" onChange={vi.fn()} label="시작일" />)

    expect(screen.getByRole('button', { name: '시작일 2024. 06. 14.' })).toBeInTheDocument()
  })

  it('describedBy 를 단추의 aria-describedby 로 넘긴다', () => {
    render(<DateField value="2024-06-14" onChange={vi.fn()} describedBy="period-error" testId="field" />)

    expect(screen.getByTestId('field')).toHaveAttribute('aria-describedby', 'period-error')
  })

  it('inline 에서도 고른 날을 넘긴다', async () => {
    const onChange = vi.fn()
    render(<DateField value="2024-06-14" onChange={onChange} variant="inline" testId="field" />)

    await userEvent.click(screen.getByTestId('field'))
    await userEvent.click(dayButton('3'))

    expect(onChange).toHaveBeenCalledWith('2024-06-03')
  })
})

describe('DateField 빠른 선택', () => {
  beforeEach(() => {
    vi.useFakeTimers({ toFake: ['Date'] })
    vi.setSystemTime(new Date('2026-03-31T12:00:00+09:00'))
  })

  afterEach(() => {
    vi.useRealTimers()
  })

  it('빠른 이동은 기본으로 보이고, 달력을 오늘에서 그만큼 전 달로 넘기기만 하고 값은 그대로 둔다', async () => {
    const onChange = vi.fn()
    render(<DateField value="2026-03-31" onChange={onChange} testId="field" />)

    await userEvent.click(screen.getByTestId('field'))
    await userEvent.click(screen.getByRole('button', { name: '3개월 전' }))

    expect(onChange).not.toHaveBeenCalled()
    expect(screen.getByRole('dialog')).toBeInTheDocument()
    expect(screen.getByLabelText('연도 선택')).toHaveValue('2025')
    expect(screen.getByLabelText('월 선택')).toHaveValue('11')

    await userEvent.click(screen.getByRole('button', { name: '1년 전' }))
    expect(screen.getByLabelText('연도 선택')).toHaveValue('2025')
    expect(screen.getByLabelText('월 선택')).toHaveValue('2')

    // 넘어간 달에서 날짜를 누를 때 값이 정해짐
    await userEvent.click(dayButton('10'))
    expect(onChange).toHaveBeenCalledWith('2025-03-10')
  })

  it('min 이 든 달보다 앞서는 빠른 이동은 누를 수 없다', async () => {
    render(<DateField value="2026-03-31" onChange={vi.fn()} min="2025-12-15" testId="field" />)

    await userEvent.click(screen.getByTestId('field'))

    expect(screen.getByRole('button', { name: '3개월 전' })).toBeEnabled()
    expect(screen.getByRole('button', { name: '6개월 전' })).toBeDisabled()
  })

  it('presets={false} 면 빠른 이동 버튼이 없다', async () => {
    render(<DateField value="2026-03-31" onChange={vi.fn()} presets={false} testId="field" />)

    await userEvent.click(screen.getByTestId('field'))

    expect(screen.queryByRole('button', { name: '1개월 전' })).toBeNull()
  })
})
