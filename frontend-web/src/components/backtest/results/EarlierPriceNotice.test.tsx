import { describe, it, expect } from 'vitest'
import { render, screen } from '@testing-library/react'
import { EarlierPriceNotice } from './EarlierPriceNotice'

describe('EarlierPriceNotice', () => {
  it('종료일 종가로 계산했으면 그리지 않음', () => {
    const { container: none } = render(<EarlierPriceNotice prices={undefined} />)
    const { container: empty } = render(<EarlierPriceNotice prices={[]} />)

    expect(none).toBeEmptyDOMElement()
    expect(empty).toBeEmptyDOMElement()
  })

  it('종료일 전 종가로 계산한 종목마다 그 종가의 날짜를 한 줄로 보임', () => {
    render(<EarlierPriceNotice prices={[{ symbol: 'QQQ', date: '2024-06-28' }, { symbol: 'PTA', date: '2024-06-21' }]} />)

    expect(screen.getByRole('note')).toHaveTextContent('종료일에 일봉이 없어 그 전 종가로 계산한 종목: QQQ(2024-06-28) · PTA(2024-06-21)')
  })
})
