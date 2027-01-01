import { describe, it, expect } from 'vitest'
import { render, screen } from '@testing-library/react'
import { TotalAssetsSummary } from './TotalAssetsSummary'

const format = (amount: number) => `${amount}원`

describe('TotalAssetsSummary', () => {
  it('환율을 못 받아 대체 환율로 셌으면 현재 환율 대신 임시 환율이라고 알린다', () => {
    render(<TotalAssetsSummary totalAssets={1000} accountCount={1} currentExchangeRate={1350} formatBalance={format} exchangeRateFallback />)

    expect(screen.getByText('환율을 불러오지 못해 임시 환율 ₩1,350.00/USD 로 셌습니다')).toBeInTheDocument()
    expect(screen.queryByText(/현재 환율/)).toBeNull()
  })

  it('주식 평가액을 못 받았으면 총자산이 현금만이라고 알린다', () => {
    render(<TotalAssetsSummary totalAssets={1000} accountCount={1} currentExchangeRate={1350} formatBalance={format} stocksUnavailable />)

    expect(screen.getByText('주식 평가액을 불러오지 못해 현금만 셌습니다')).toBeInTheDocument()
  })

  it('현재가가 없는 종목을 총자산에서 뺐다고 알린다', () => {
    render(<TotalAssetsSummary totalAssets={1000} accountCount={1} currentExchangeRate={1350} formatBalance={format} unpricedSymbols={['XYZ', 'ABC']} />)

    expect(screen.getByText('현재가가 없는 종목(XYZ, ABC)은 뺐습니다')).toBeInTheDocument()
  })

  it('주식 평가액을 받았으면 안내가 없다', () => {
    render(<TotalAssetsSummary totalAssets={1000} accountCount={1} currentExchangeRate={1350} formatBalance={format} />)

    expect(screen.queryByText('주식 평가액을 불러오지 못해 현금만 셌습니다')).not.toBeInTheDocument()
    expect(screen.queryByText(/현재가가 없는 종목/)).not.toBeInTheDocument()
  })
})
