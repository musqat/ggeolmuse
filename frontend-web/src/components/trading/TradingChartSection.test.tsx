import { describe, it, expect, vi } from 'vitest'
import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import TradingChartSection from './TradingChartSection'

// jsdom 에는 캔버스가 없음
vi.mock('@/components/charts/trading/CandlestickChart', () => ({ default: () => null }))

const renderSection = (state: { chartFailed?: boolean; onReload?: () => void } = {}) =>
  render(
    <TradingChartSection
      timeframe="1년"
      onTimeframeChange={vi.fn()}
      chartData={[]}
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

  it('받은 일봉이 없으면 데이터 없음을 보인다', () => {
    renderSection()

    expect(screen.getByText('차트 데이터가 없습니다')).toBeInTheDocument()
  })
})
