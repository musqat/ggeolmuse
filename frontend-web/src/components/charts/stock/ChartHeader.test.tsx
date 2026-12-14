import { describe, it, expect, vi } from 'vitest'
import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { ChartHeader } from './ChartHeader'

const LAST = { time: '2025-06-30', open: 100, high: 101, low: 99, close: 100, volume: 1000 }

const renderHeader = (change: number, changePercent: number) =>
  render(
    <ChartHeader symbol="AAPL" companyName="Apple Inc." summary={{ last: LAST, change, changePercent }} onSearch={vi.fn()} onAiAnalysis={vi.fn()} />
  )

describe('ChartHeader', () => {
  it('모의 매매 · 백테스트 단추는 받은 동작을 부르고, 동작이 없으면 단추도 없다', async () => {
    const onTrade = vi.fn()
    const onBacktest = vi.fn()
    const { unmount } = render(
      <ChartHeader symbol="AAPL" companyName="" summary={null} onSearch={vi.fn()} onAiAnalysis={vi.fn()} onTrade={onTrade} onBacktest={onBacktest} />
    )

    await userEvent.click(screen.getByRole('button', { name: '모의 매매' }))
    await userEvent.click(screen.getByRole('button', { name: '백테스트' }))
    expect(onTrade).toHaveBeenCalledOnce()
    expect(onBacktest).toHaveBeenCalledOnce()
    unmount()

    renderHeader(1, 1)
    expect(screen.queryByRole('button', { name: '모의 매매' })).toBeNull()
  })

  it('반올림해 0 이 되는 등락은 부호 · 손실 색 · 내림 화살표 없음', () => {
    const { container } = renderHeader(-0.004, -0.004)

    const change = screen.getByText('$0.00 (0.00%)')
    expect(change.parentElement).not.toHaveClass('text-loss')
    expect(container.querySelector('.lucide-trending-down')).toBeNull()
  })

  it('내린 등락은 손실 색과 내림 화살표', () => {
    const { container } = renderHeader(-1.5, -1.48)

    expect(screen.getByText('-$1.50 (-1.48%)').parentElement).toHaveClass('text-loss')
    expect(container.querySelector('.lucide-trending-down')).not.toBeNull()
  })
})
