import { describe, it, expect } from 'vitest'
import { fireEvent, render, screen } from '@testing-library/react'
import { InfoTip } from './InfoTip'

const button = () => screen.getByRole('button', { name: '변동성 설명' })
const show = () => render(<InfoTip name="변동성" lines={['얼마나 크게 오르내리는지', '낮을수록 안정적']} />)

describe('InfoTip', () => {
  it('마우스를 올리면 설명을 띄우고 벗어나면 닫는다', () => {
    show()
    expect(screen.queryByRole('tooltip')).toBeNull()

    fireEvent.mouseEnter(button().parentElement!)
    expect(screen.getByRole('tooltip')).toHaveTextContent('얼마나 크게 오르내리는지낮을수록 안정적')
    expect(button()).toHaveAttribute('aria-describedby', screen.getByRole('tooltip').id)

    fireEvent.mouseLeave(button().parentElement!)
    expect(screen.queryByRole('tooltip')).toBeNull()
  })

  it('누르면 열린 채로 두고 다시 누르거나 Esc · 다른 곳으로 가면 닫는다', () => {
    show()
    fireEvent.click(button())
    expect(screen.getByRole('tooltip')).toBeInTheDocument()
    fireEvent.click(button())
    expect(screen.queryByRole('tooltip')).toBeNull()

    fireEvent.click(button())
    fireEvent.keyDown(button(), { key: 'Escape' })
    expect(screen.queryByRole('tooltip')).toBeNull()

    fireEvent.click(button())
    fireEvent.blur(button())
    expect(screen.queryByRole('tooltip')).toBeNull()
  })
})
