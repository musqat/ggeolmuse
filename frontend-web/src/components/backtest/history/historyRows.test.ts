import { describe, it, expect } from 'vitest'
import type { BacktestHistoryDto } from '../../../services/api'
import { settingDiff, sortHistory } from './historyRows'

const row = (id: number, createdAt: string, totalReturnPercent?: number | null, mdd?: number | null): BacktestHistoryDto => ({
  id,
  userId: 'u',
  backtestType: 'STRATEGY_SIMULATION',
  requestParams: '{}',
  fxRateMode: 'auto',
  createdAt,
  totalReturnPercent,
  mdd,
})

describe('sortHistory', () => {
  const rows = [
    row(1, '2026-12-01T09:00:00', 10, -30),
    row(2, '2026-12-03T09:00:00', null, null),
    row(3, '2026-12-02T09:00:00', 25, -12),
    row(4, '2026-12-04T09:00:00', 10, -5),
  ]
  const ids = (sorted: BacktestHistoryDto[]) => sorted.map((r) => r.id)

  it('최근 순은 실행 일시 내림차순', () => {
    expect(ids(sortHistory(rows, 'recent'))).toEqual([4, 2, 3, 1])
  })

  it('수익률 높은 순, 같으면 최근 것 먼저, 값이 없는 옛 기록은 끝', () => {
    expect(ids(sortHistory(rows, 'return'))).toEqual([3, 4, 1, 2])
  })

  it('낙폭 얕은 순(0 에 가까운 것 먼저)', () => {
    expect(ids(sortHistory(rows, 'mdd'))).toEqual([4, 3, 1, 2])
  })

  it('받은 목록은 그대로 둔다', () => {
    sortHistory(rows, 'return')
    expect(ids(rows)).toEqual([1, 2, 3, 4])
  })
})

describe('settingDiff', () => {
  it('값이 다른 칸만 왼쪽 차례대로, 한쪽에만 있는 칸은 빈 표시와 함께', () => {
    const left = JSON.stringify({ symbol: 'QQQ', shortWindow: 20, longWindow: 60, userId: 'a' })
    const right = JSON.stringify({ symbol: 'QQQ', shortWindow: 50, longWindow: 60, userId: 'b', trailingStopPercent: 10 })

    expect(settingDiff(left, right)).toEqual([
      { key: 'shortWindow', label: '짧은 기간', left: '20', right: '50' },
      { key: 'trailingStopPercent', label: 'trailingStopPercent', left: '-', right: '10' },
    ])
  })

  it('목록 · 객체 칸은 내용으로 비교하고 JSON 글로 보인다', () => {
    const left = JSON.stringify({ symbols: ['SPY', 'QQQ'] })
    const right = JSON.stringify({ symbols: ['SPY', 'QQQ'], assets: [{ symbol: 'SPY' }] })

    expect(settingDiff(left, right)).toEqual([{ key: 'assets', label: '종목 구성', left: '-', right: '[{"symbol":"SPY"}]' }])
  })

  it('깨진 JSON 은 빈 설정으로 본다', () => {
    expect(settingDiff('{broken', JSON.stringify({ symbol: 'SPY' }))).toEqual([{ key: 'symbol', label: '종목', left: '-', right: 'SPY' }])
  })

  it('체결 시점은 화면 이름으로, 금액은 원 단위로, 비율은 백분율로 보인다', () => {
    const left = JSON.stringify({ executionTiming: 'NEXT_DAY_OPEN', investmentAmount: 1000000, takeProfitRate: 0.2, tradingFeeRate: 0.001, slippageRate: 0.002 })
    const right = JSON.stringify({ executionTiming: 'SAME_DAY_CLOSE', investmentAmount: 3000000, takeProfitRate: 0.15 })

    expect(settingDiff(left, right)).toEqual([
      { key: 'executionTiming', label: '체결 시점', left: '다음 거래일 시가', right: '신호 난 날 종가' },
      { key: 'investmentAmount', label: '원금', left: '₩1,000,000', right: '₩3,000,000' },
      { key: 'takeProfitRate', label: '익절', left: '20%', right: '15%' },
      { key: 'tradingFeeRate', label: '수수료율', left: '0.1%', right: '-' },
      { key: 'slippageRate', label: '슬리피지율', left: '0.2%', right: '-' },
    ])
  })

  it('null 과 칸 없음은 같은 빈 값으로 보고 줄을 만들지 않는다', () => {
    const left = JSON.stringify({ symbol: 'AAPL', sharesPerPurchase: null, taxSale: null })
    const right = JSON.stringify({ symbol: 'AAPL', executionTiming: null })

    expect(settingDiff(left, right)).toEqual([])
  })
})
