import { describe, it, expect, vi } from 'vitest'
import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import type { CandlestickChartData } from '@/types/ohlc'
import TradingChartSection from './TradingChartSection'

// jsdom 에는 캔버스가 없음
vi.mock('@/components/charts/KLineChartComponent', () => ({
  default: ({ symbol }: { symbol?: string }) => <p>{`차트 종목 ${symbol}`}</p>,
}))

const renderSection = (state: { chartFailed?: boolean; onReload?: () => void; chartData?: CandlestickChartData[] } = {}) =>
  render(
    <TradingChartSection
      symbol="AAPL"
      timeframe="1년"
      onTimeframeChange={vi.fn()}
      chartData={state.chartData ?? []}
      chartLoading={false}
      customStartDate=""
      customEndDate=""
      onCustomStartDateChange={vi.fn()}
      onCustomEndDateChange={vi.fn()}
      chartFailed={state.chartFailed ?? false}
      onReload={state.onReload ?? vi.fn()}
    />
  )

describe('TradingChartSection', () => {
  it('일봉을 못 받으면 데이터 없음 대신 오류와 다시 시도를 보인다', async () => {
    const onReload = vi.fn()
    renderSection({ chartFailed: true, onReload })

    expect(screen.getByRole('alert')).toHaveTextContent('차트를 불러오지 못했습니다')
    expect(screen.queryByText('차트 데이터가 없습니다')).toBeNull()
    await userEvent.click(screen.getByRole('button', { name: '다시 시도' }))
    expect(onReload).toHaveBeenCalledOnce()
  })

  it('차트에 종목을 넘겨 종목이 바뀐 것을 알 수 있다', () => {
    renderSection({ chartData: [{ time: '2026-12-28', open: 1, high: 1, low: 1, close: 1, volume: 1 }] })
    expect(screen.getByText('차트 종목 AAPL')).toBeInTheDocument()
  })

  it('받은 일봉이 없으면 데이터 없음을 보인다', () => {
    renderSection()

    expect(screen.getByText('차트 데이터가 없습니다')).toBeInTheDocument()
  })
})
