import { describe, it, expect, vi, beforeAll } from 'vitest'
import { act, render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import KLineChartComponent from './KLineChartComponent'

// 차트 본체 가짜(jsdom 에는 캔버스가 없음)
const chart = vi.hoisted(() => ({
  setStyles: vi.fn(),
  createIndicator: vi.fn(() => 'pane'),
  removeIndicator: vi.fn(),
  applyNewData: vi.fn(),
  setPriceVolumePrecision: vi.fn(),
  resize: vi.fn(),
  createOverlay: vi.fn<(overlay: { name: string; onDrawEnd: () => boolean; onRemoved: (event: { overlay: { id: string } }) => boolean }) => string | null>(() => null),
  removeOverlay: vi.fn(),
}))

vi.mock('klinecharts', () => ({
  init: () => chart,
  dispose: vi.fn(),
  LineType: { Solid: 'solid', Dashed: 'dashed' },
  TooltipShowRule: { Always: 'always', FollowCross: 'follow_cross' },
}))

beforeAll(() => {
  globalThis.ResizeObserver = class {
    observe() {}
    disconnect() {}
    unobserve() {}
  } as unknown as typeof ResizeObserver
})

describe('KLineChartComponent', () => {
  it.each(['dark', 'light'])('%s 테마에서 거래량 막대는 캔들과 같은 오름 · 내림 색이다', (theme) => {
    document.documentElement.dataset.theme = theme
    chart.setStyles.mockClear()
    render(<KLineChartComponent symbol="AAPL" data={[]} />)

    const styles = chart.setStyles.mock.calls[0][0] as {
      candle: { bar: { upColor: string; downColor: string } }
      indicator: { bars: { upColor: string; downColor: string }[] }
    }
    const [bars] = styles.indicator.bars
    expect(bars.upColor.startsWith(styles.candle.bar.upColor)).toBe(true)
    expect(bars.downColor.startsWith(styles.candle.bar.downColor)).toBe(true)
    delete document.documentElement.dataset.theme
  })

  it.each(['dark', 'light'])('%s 테마에서 y축 현재가 표시는 캔들과 같은 오름 · 내림 색이다', (theme) => {
    document.documentElement.dataset.theme = theme
    chart.setStyles.mockClear()
    render(<KLineChartComponent symbol="AAPL" data={[]} />)

    const styles = chart.setStyles.mock.calls[0][0] as {
      candle: {
        bar: { upColor: string; downColor: string }
        priceMark?: { last?: { upColor: string; downColor: string } }
      }
    }
    expect(styles.candle.priceMark?.last?.upColor).toBe(styles.candle.bar.upColor)
    expect(styles.candle.priceMark?.last?.downColor).toBe(styles.candle.bar.downColor)
    delete document.documentElement.dataset.theme
  })

  it('RSI 를 켜면 라벨대로 14 하나로 그린다', async () => {
    render(<KLineChartComponent symbol="AAPL" data={[]} showIndicatorPanel />)

    await userEvent.click(screen.getByRole('checkbox', { name: 'RSI (14)' }))

    expect(chart.createIndicator).toHaveBeenCalledWith(
      { name: 'RSI', calcParams: [14] },
      false,
      expect.objectContaining({ gap: { top: 32 } }),
    )
  })

  it('그리는 중인 도구를 다시 누르면 그 선만 지우고, 다 그리면 도구 선택이 풀린다', async () => {
    chart.createOverlay.mockReset().mockReturnValueOnce('line-1').mockReturnValueOnce('line-2')
    chart.removeOverlay.mockClear()
    render(<KLineChartComponent symbol="AAPL" data={[]} showIndicatorPanel />)
    const tool = screen.getByTitle('추세선')

    await userEvent.click(tool)
    act(() => {
      chart.createOverlay.mock.calls[0][0].onDrawEnd()
    })
    expect(tool).toHaveAttribute('aria-pressed', 'false')

    await userEvent.click(tool)
    await userEvent.click(tool)
    expect(chart.createOverlay).toHaveBeenCalledTimes(2)
    expect(chart.removeOverlay.mock.calls).toEqual([['line-2']])
    expect(tool).toHaveAttribute('aria-pressed', 'false')
  })

  it('그리던 선이 지워지면(오른쪽 클릭) 도구 선택이 풀리고, 다 그린 선이 지워지면 그대로다', async () => {
    chart.createOverlay.mockReset().mockReturnValueOnce('line-1')
    render(<KLineChartComponent symbol="AAPL" data={[]} showIndicatorPanel />)
    const tool = screen.getByTitle('추세선')
    await userEvent.click(tool)
    const { onRemoved } = chart.createOverlay.mock.calls[0][0]

    act(() => { onRemoved({ overlay: { id: 'line-0' } }) })
    expect(tool).toHaveAttribute('aria-pressed', 'true')

    act(() => { onRemoved({ overlay: { id: 'line-1' } }) })
    expect(tool).toHaveAttribute('aria-pressed', 'false')
  })

  it.each([
    ['1달러 아래면 소수 여섯째', 0.034935, 6],
    ['1달러부터는 소수 둘째', 115.97, 2],
  ])('마지막 종가가 %s 자리까지 보인다', (_, close, digits) => {
    chart.setPriceVolumePrecision.mockClear()
    const bar = { time: '2026-12-28', open: close, high: close, low: close, close, volume: 1 }
    render(<KLineChartComponent symbol="AAPL" data={[bar]} />)

    expect(chart.setPriceVolumePrecision).toHaveBeenLastCalledWith(digits, 0)
  })

  it('종목이 바뀌면 그린 선을 모두 지우고, 같은 종목의 새 데이터면 둔다', () => {
    const { rerender } = render(<KLineChartComponent symbol="AAPL" data={[]} />)
    chart.removeOverlay.mockClear()

    rerender(<KLineChartComponent symbol="AAPL" data={[]} />)
    expect(chart.removeOverlay).not.toHaveBeenCalled()

    rerender(<KLineChartComponent symbol="MSFT" data={[]} />)
    expect(chart.removeOverlay).toHaveBeenCalledExactlyOnceWith()
  })

  it('그리기 도구는 모두 차트 라이브러리에 있는 이름이다', async () => {
    const library = await vi.importActual<typeof import('klinecharts')>('../../../node_modules/klinecharts/dist/index.esm.js')
    chart.createOverlay.mockReset()
    render(<KLineChartComponent symbol="AAPL" data={[]} showIndicatorPanel />)

    for (const title of ['추세선', '수평선', '수직선', '피보나치', '선분']) await userEvent.click(screen.getByTitle(title))

    const names = chart.createOverlay.mock.calls.map(([overlay]) => overlay.name)
    expect(names).toHaveLength(5)
    expect(library.getSupportedOverlays()).toEqual(expect.arrayContaining(names))
  })
})
