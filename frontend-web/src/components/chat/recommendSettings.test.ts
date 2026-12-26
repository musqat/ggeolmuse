import { describe, it, expect } from 'vitest'
import type { RecommendResponse } from '@services/aiChatApi'
import { describeRecommendation, settingsFromRecommendation } from './recommendSettings'

const rec = (over: Partial<RecommendResponse>): RecommendResponse => ({
  dialog_id: 'd', ask: null, mode: 'SIMPLE', symbols: [], start_date: null, end_date: null, amount: null, note: null,
  rejected: null, remaining: 4, ...over,
})

describe('settingsFromRecommendation', () => {
  it('적립식은 종목 · 기간 · 회당 금액을 채우고 세부 설정은 화면 기본값에 둔다', () => {
    const settings = settingsFromRecommendation(
      rec({ mode: 'DCA', symbols: ['AAPL'], start_date: '2021-10-16', end_date: '2026-10-16', amount: 1000000 }),
    )

    expect(settings?.mode).toBe('dca')
    expect(settings?.symbol).toBe('AAPL')
    expect(settings?.period).toMatchObject({ start: '2021-10-16', end: '2026-10-16', agoOn: false })
    expect(settings?.options).toBeUndefined()
    expect(settings?.modes.dca).toMatchObject({ unit: 'AMOUNT', amount: '1000000' })
  })

  it('말하지 않은 기간 · 금액은 비워 화면 기본값을 쓴다', () => {
    const settings = settingsFromRecommendation(rec({ mode: 'MA_CROSS', symbols: ['TSLA'] }))

    expect(settings?.period).toBeUndefined()
    expect(settings?.modes['ma-cross']).not.toHaveProperty('amount')
    expect(settings?.modes['ma-cross']).not.toHaveProperty('partialTakeProfits')
  })

  it('끝 날짜만 말하면 시작일은 끝 날짜부터 1년 전으로 세게 둔다', () => {
    const settings = settingsFromRecommendation(rec({ mode: 'SIMPLE', symbols: ['AAPL'], end_date: '2020-12-31' }))

    expect(settings?.period).toEqual({ end: '2020-12-31', agoOn: true })
  })

  it('조건부 회당 금액이 기본 예산보다 크면 예산을 회당 금액의 10배로 채운다', () => {
    const budgetOf = (amount: number) =>
      settingsFromRecommendation(rec({ mode: 'CONDITIONAL_PURCHASE', symbols: ['AAPL'], amount }))?.modes.conditional as { budget?: string }

    expect(budgetOf(2000000).budget).toBe('20000000')
    expect(budgetOf(1000000)).not.toHaveProperty('budget')
  })

  it.each([['MA_CROSS', 'ma-cross'], ['MA_BAND', 'ma-band']])('%s 추천은 체결 시점을 화면 기본값(다음 거래일 시가)으로 채운다', (mode, key) => {
    expect(settingsFromRecommendation(rec({ mode, symbols: ['TSLA'] }))?.modes[key as 'ma-cross']).toMatchObject({ executionTiming: 'NEXT_DAY_OPEN' })
  })

  it('포트폴리오는 종목을 같은 비중으로 나누고 총액을 채운다', () => {
    const settings = settingsFromRecommendation(rec({ mode: 'PORTFOLIO', symbols: ['AAPL', 'MSFT', 'NVDA'], amount: 9000000 }))
    const portfolio = settings?.modes.portfolio as { rows: { symbol: string; weight: string }[]; allocation: string; total: string }

    expect(portfolio.allocation).toBe('WEIGHT')
    expect(portfolio.total).toBe('9000000')
    expect(portfolio.rows.map((row) => [row.symbol, row.weight])).toEqual([['AAPL', '33.33'], ['MSFT', '33.33'], ['NVDA', '33.34']])
  })

  it('종목 비교는 종목 목록과 금액을 채운다', () => {
    const settings = settingsFromRecommendation(rec({ mode: 'SYMBOL_COMPARISON', symbols: ['AAPL', 'MSFT'], amount: 500 }))

    expect(settings?.modes['compare-symbols']).toEqual({ symbols: ['AAPL', 'MSFT'], investment: '500' })
  })

  it('전략 비교는 전략 칩을 비우지 않고 화면 기본 전략을 쓴다', () => {
    const settings = settingsFromRecommendation(rec({ mode: 'STRATEGY_COMPARISON', symbols: ['AAPL'] }))

    expect(settings?.modes['compare-strategies']).not.toHaveProperty('chips')
  })

  it('이동평균 교차 · 조건부는 추천의 창 길이 · 손절 · 익절 · 하락률을 요청 칸 그대로 채운다', () => {
    const cross = settingsFromRecommendation(
      rec({ mode: 'MA_CROSS', symbols: ['AAPL'], options: { shortWindow: 20, longWindow: 60 } }),
    )
    const conditional = settingsFromRecommendation(
      rec({ mode: 'CONDITIONAL_PURCHASE', symbols: ['AAPL'], options: { dropPercentage: 0.05, takeProfitRate: 0.3, stopLossRate: 0.1 } }),
    )

    expect(cross?.modes['ma-cross']).toMatchObject({ short: '20', long: '60' })
    expect(conditional?.modes.conditional).toMatchObject({ percent: '5', takeProfit: '30', stopLoss: '10' })
  })

  it('조건부는 추천의 조건 방향을 채우고 말하지 않았으면 화면 기본 방향', () => {
    const rise = settingsFromRecommendation(rec({ mode: 'CONDITIONAL_PURCHASE', symbols: ['AAPL'], direction: 'RISE' }))
    const unsaid = settingsFromRecommendation(rec({ mode: 'CONDITIONAL_PURCHASE', symbols: ['AAPL'] }))

    expect(rise?.modes.conditional).toMatchObject({ direction: 'RISE' })
    expect(unsaid?.modes.conditional).toMatchObject({ direction: 'DROP' })
  })

  it('거절이면 설정이 없다', () => {
    expect(settingsFromRecommendation(rec({ mode: null, rejected: '전략을 말해 주세요' }))).toBeNull()
  })
})

describe('describeRecommendation', () => {
  it('모드 · 종목 · 기간 · 금액을 한 줄씩 보인다', () => {
    expect(describeRecommendation(rec({ mode: 'DCA', symbols: ['AAPL'], start_date: '2021-10-16', end_date: '2026-10-16', amount: 1000000 }))).toEqual([
      '모드: 적립식',
      '종목: AAPL',
      '기간: 2021-10-16 ~ 2026-10-16',
      '금액: ₩1,000,000',
    ])
  })

  it('말하지 않은 값은 화면 기본값을 실제 값으로 보인다', () => {
    expect(describeRecommendation(rec({ mode: 'SIMPLE', symbols: ['NVDA'] }))).toEqual([
      '모드: 단순', '종목: NVDA', '기간: 최근 1년 (기본값)', '금액: ₩300,000 (기본값)',
    ])
    expect(describeRecommendation(rec({ mode: 'DCA', symbols: ['TSLA'], start_date: '2021-10-16' }))).toEqual([
      '모드: 적립식', '종목: TSLA', '기간: 2021-10-16 ~ 오늘', '금액: ₩100,000 (기본값)',
    ])
  })

  it('조건부는 기본 조건을, 여러 종목 모드는 말한 종목과 모드의 기본 금액을 보인다', () => {
    expect(describeRecommendation(rec({ mode: 'CONDITIONAL_PURCHASE', symbols: ['TSLA'] }))).toContain('조건: 5% 떨어질 때마다 (기본값)')
    expect(describeRecommendation(rec({ mode: 'PORTFOLIO', symbols: ['AAPL', 'MSFT'] }))).toEqual(
      expect.arrayContaining(['종목: AAPL, MSFT', '금액: ₩10,000,000 (기본값)']),
    )
  })

  it('추천한 창 길이 · 손절 · 익절 · 하락률을 한 줄씩 보인다', () => {
    expect(describeRecommendation(rec({ mode: 'MA_CROSS', symbols: ['AAPL'], options: { shortWindow: 20, longWindow: 60 } })))
      .toContain('이동평균: 20일 · 60일')
    expect(describeRecommendation(rec({
      mode: 'CONDITIONAL_PURCHASE', symbols: ['TSLA'], options: { stopLossRate: 0.1, takeProfitRate: 0.25 },
    }))).toEqual(expect.arrayContaining(['손절: 10%', '익절: 25%']))
    expect(describeRecommendation(rec({ mode: 'MA_BAND', symbols: ['AAPL'], options: { bandWindow: 30 } })))
      .toContain('밴드 기간: 30일')
    expect(describeRecommendation(rec({ mode: 'CONDITIONAL_PURCHASE', symbols: ['TSLA'], options: { dropPercentage: 0.07 } })))
      .toContain('조건: 7% 떨어질 때마다')
  })

  it('조건부는 추천한 방향으로 조건을 보인다', () => {
    expect(describeRecommendation(rec({
      mode: 'CONDITIONAL_PURCHASE', symbols: ['TSLA'], direction: 'RISE', options: { dropPercentage: 0.07 },
    }))).toContain('조건: 7% 오를 때마다')
    expect(describeRecommendation(rec({ mode: 'CONDITIONAL_PURCHASE', symbols: ['TSLA'], direction: 'RISE' })))
      .toContain('조건: 5% 오를 때마다 (기본값)')
  })

  it('모드에 칸이 없어 넣지 못한 값을 마지막 줄에 알린다', () => {
    const lines = describeRecommendation(rec({
      mode: 'SIMPLE', symbols: ['AAPL'], options: {}, dropped: { stopLossRate: 0.1, takeProfitRate: 0.2 },
    }))

    expect(lines.at(-1)).toBe('넣지 못한 값: 손절 10% · 익절 20% (단순 모드에 칸이 없어요)')
    expect(describeRecommendation(rec({ mode: 'SIMPLE', symbols: ['AAPL'] })).some((line) => line.startsWith('넣지 못한'))).toBe(false)
  })
})
