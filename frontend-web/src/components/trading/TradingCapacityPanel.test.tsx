import { describe, it, expect, vi, beforeEach } from 'vitest'
import { render, screen, waitFor } from '@testing-library/react'
import { AxiosError } from 'axios'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import TradingCapacityPanel from './TradingCapacityPanel'
import { tradeApi } from '../../services/api'
import type { PriceType } from '@/utils/priceUtils'

vi.mock('../../services/api', () => ({
  tradeApi: { canBuy: vi.fn(), canSell: vi.fn() },
}))

const canBuy = vi.mocked(tradeApi.canBuy)
const canSell = vi.mocked(tradeApi.canSell)

beforeEach(() => {
  canBuy.mockReset()
  canBuy.mockResolvedValue({ data: { maxShares: 9, availableBalance: 90 } } as never)
  canSell.mockReset()
  canSell.mockResolvedValue({ data: { currentHoldings: 10, maxSellableShares: 10, totalValue: 996.5 } } as never)
})

const OHLC = { open: 9, high: 9.5, low: 8.5, close: 9 }

function renderPanel(orderType: 'buy' | 'sell', priceType: PriceType, currentPrice: number) {
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } })
  render(
    <QueryClientProvider client={client}>
      <TradingCapacityPanel
        accountId={3}
        symbol="TSLL"
        tradeDate="2026-10-05"
        orderType={orderType}
        priceType={priceType}
        currentPrice={currentPrice}
        ohlc={OHLC}
      />
    </QueryClientProvider>
  )
  return client
}

const renderBuyPanel = (priceType: PriceType, currentPrice: number) => renderPanel('buy', priceType, currentPrice)

describe('TradingCapacityPanel', () => {
  it('고른 가격 유형을 매수 가능 수량 요청에 싣는다', async () => {
    renderBuyPanel('high', 9.1)

    await waitFor(() => expect(canBuy).toHaveBeenCalled())
    expect(canBuy).toHaveBeenCalledWith({
      accountId: '3',
      symbol: 'TSLL',
      tradeDate: '2026-10-05',
      priceType: 'HIGH',
      manualPrice: undefined,
    })
  })

  it('지정가는 입력한 가격을 같이 싣는다', async () => {
    renderBuyPanel('limit', 9)

    await waitFor(() => expect(canBuy).toHaveBeenCalled())
    expect(canBuy).toHaveBeenCalledWith(
      expect.objectContaining({ priceType: 'MANUAL', manualPrice: 9 })
    )
  })

  it('슬리피지·수수료를 넣은 수량이라고 알린다', async () => {
    renderBuyPanel('close', 8.97)

    expect(
      await screen.findByText('기준가 $8.97 · 슬리피지·수수료 포함 최대 9주 매수 가능')
    ).toBeInTheDocument()
  })

  it('주문 뒤 trade 쿼리를 무효화하면 매수 가능 수량을 다시 받는다', async () => {
    const client = renderBuyPanel('close', 8.97)
    await waitFor(() => expect(canBuy).toHaveBeenCalledTimes(1))

    await client.invalidateQueries({ queryKey: ['trade'] })

    await waitFor(() => expect(canBuy).toHaveBeenCalledTimes(2))
  })

  it('지정가에는 슬리피지가 없어 수수료만 넣었다고 알린다', async () => {
    renderBuyPanel('limit', 9)

    expect(
      await screen.findByText('지정가 $9.00 · 수수료 포함 최대 9주 매수 가능')
    ).toBeInTheDocument()
  })

  it('가능 수량을 세는 동안 계산 중이라고 알린다', () => {
    canBuy.mockReturnValue(new Promise(() => {}) as never)
    renderBuyPanel('close', 8.97)

    expect(screen.getByText('거래 가능 수량 계산 중...')).toBeInTheDocument()
    expect(screen.getByRole('status', { name: '불러오는 중' })).toHaveClass('h-6')
  })

  it('매도 칸은 슬리피지 · 수수료를 뺀 받을 금액을 보인다', async () => {
    renderPanel('sell', 'close', 100)

    expect(await screen.findByText('받을 금액(슬리피지·수수료 뺌)')).toBeInTheDocument()
    expect(screen.getByText('$996.50')).toBeInTheDocument()
    expect(screen.queryByText('현재 평가액')).toBeNull()
  })

  it('매도 가능 수량은 고른 거래일 기준이고 뒤 날짜 거래까지 반영했다고 알림', async () => {
    renderPanel('sell', 'close', 100)

    expect(await screen.findByText('2026-10-05 매도 가능 10주(뒤 날짜 거래까지 반영)')).toBeInTheDocument()
    expect(screen.queryByText(/FIFO|이전에 매수한/)).toBeNull()
  })

  it('지정가 매도는 수수료만 뺐다고 알린다', async () => {
    renderPanel('sell', 'limit', 9)

    expect(await screen.findByText('받을 금액(수수료 뺌)')).toBeInTheDocument()
  })

  it('가능 수량을 못 받으면 칸을 숨기지 않고 안내를 보인다', async () => {
    canBuy.mockRejectedValue(new Error('503'))
    renderBuyPanel('close', 9.1)

    expect(await screen.findByText('거래 가능 수량을 불러오지 못했습니다')).toBeInTheDocument()
  })

  it('서버가 문구를 주면 그대로 보인다', async () => {
    canBuy.mockRejectedValue(new AxiosError('x', 'ERR_BAD_REQUEST', undefined, null, {
      status: 400, statusText: '', headers: {}, config: {} as never, data: { detail: '거래일이 휴장일입니다' },
    }))
    renderBuyPanel('close', 9.1)

    expect(await screen.findByText('거래일이 휴장일입니다')).toBeInTheDocument()
  })

  it('저가 ~ 고가 밖 지정가는 묻지 않고 선택 가능 범위를 보인다', async () => {
    renderBuyPanel('limit', 15)

    expect(await screen.findByText(/선택 가능 범위: \$8\.50 ~ \$9\.50/)).toBeInTheDocument()
    expect(canBuy).not.toHaveBeenCalled()
  })

  it('지정가를 치는 동안에는 요청하지 않고 입력이 멈춘 값으로 한 번만 묻는다', async () => {
    const { rerender } = render(<></>)
    const client = new QueryClient({ defaultOptions: { queries: { retry: false } } })
    const panel = (price: number) => (
      <QueryClientProvider client={client}>
        <TradingCapacityPanel accountId={3} symbol="TSLL" tradeDate="2026-10-05" orderType="buy" priceType="limit" currentPrice={price} ohlc={{ open: 120, high: 130, low: 120, close: 125 }} />
      </QueryClientProvider>
    )
    for (const price of [1, 12, 123, 123.4, 123.45]) rerender(panel(price))

    await waitFor(() => expect(canBuy).toHaveBeenCalledTimes(1))
    expect(canBuy.mock.calls[0][0]).toMatchObject({ manualPrice: 123.45 })
  })
})
