import { describe, it, expect } from 'vitest'
import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { useBacktestOptions } from '../shared/backtestOptions'
import { YearEndSwitch } from './YearEndSwitch'

const Harness = () => {
  const options = useBacktestOptions()
  return (
    <>
      <YearEndSwitch options={options} />
      <button onClick={() => options.set('capitalGainsTax', !options.values.capitalGainsTax)}>양도세</button>
    </>
  )
}
const toggle = () => screen.getByRole('switch', { name: '연말마다 250만원 공제 채우기' })

describe('YearEndSwitch', () => {
  it('누를 때마다 켜고 끄고, 무엇을 하는지 설명을 붙인다', async () => {
    render(<Harness />)
    expect(toggle()).not.toBeChecked()
    expect(toggle()).toHaveAccessibleDescription(/이익이 250만원이 될 만큼 팔고 같은 날 다시 사 양도세를 줄임/)

    await userEvent.click(toggle())
    expect(toggle()).toBeChecked()
    await userEvent.click(toggle())
    expect(toggle()).not.toBeChecked()
  })

  it('양도세를 끄면 켤 수 없고 이유를 적는다', async () => {
    render(<Harness />)
    await userEvent.click(toggle())
    await userEvent.click(screen.getByRole('button', { name: '양도세' }))

    expect(toggle()).not.toBeChecked()
    expect(toggle()).toHaveAttribute('aria-disabled', 'true')
    expect(toggle()).toHaveAccessibleDescription('세부 설정에서 양도세를 켜면 고를 수 있음')
    await userEvent.click(toggle())
    await userEvent.click(screen.getByRole('button', { name: '양도세' }))
    expect(toggle()).toBeChecked()
  })
})
