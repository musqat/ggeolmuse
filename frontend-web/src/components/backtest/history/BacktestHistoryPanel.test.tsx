import { describe, it, expect, vi } from 'vitest'
import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { BacktestHistoryPanel } from './BacktestHistoryPanel'

function renderPanel(overrides = {}) {
  return render(
    <BacktestHistoryPanel
      historyData={[]}
      historyLoading={false}
      isAuthenticated={false}
      historyPage={0}
      setHistoryPage={vi.fn()}
      historyTotalPages={0}
      {...overrides}
    />
  )
}

describe('BacktestHistoryPanel', () => {
  it('불러오는 중이면 로딩 문구를 보여준다', () => {
    renderPanel({ historyLoading: true })

    expect(screen.getByText('로딩 중...')).toBeInTheDocument()
  })

  it('내역이 없으면 비어 있다고 알려준다', () => {
    renderPanel()

    expect(screen.getByText('아직 백테스트 히스토리가 없습니다.')).toBeInTheDocument()
  })

  it('로그인 안 했으면 이 기기에 저장된다고 안내한다', () => {
    renderPanel()

    expect(screen.getByText(/이 기기에 저장됩니다/)).toBeInTheDocument()
  })

  it('기록에 남은 모드가 있으면 요청 칸과 상관없이 그 모드로 보인다', () => {
    const record = (backtestId: string, backtestMode: string | undefined, params: object) => ({
      backtestId,
      userId: 'u',
      backtestType: 'STRATEGY_SIMULATION' as const,
      backtestMode,
      requestParams: JSON.stringify({ symbol: 'AAPL', startDate: '2023-01-01', endDate: '2026-10-23', ...params }),
      fxRateMode: 'auto' as const,
      createdAt: '2026-10-23T09:00:00',
    })
    renderPanel({
      historyData: [
        record('1', 'MA_CROSS', { purchaseDay: 5, executionTiming: 'NEXT_DAY_OPEN' }),
        record('2', undefined, { bandWindow: 20, executionTiming: 'NEXT_DAY_OPEN' }),
      ],
      historyTotalPages: 1,
    })

    expect(screen.getByText('이동평균 교차')).toBeInTheDocument()
    expect(screen.queryByText('적립식')).not.toBeInTheDocument()
    expect(screen.getByText('이동평균 밴드')).toBeInTheDocument()
  })

  it('단순 실행은 단순으로, 기간 끝은 평가일로 보여준다', () => {
    const simple = {
      backtestId: '1',
      userId: 'u',
      backtestType: 'COMPARISON' as const,
      requestParams: JSON.stringify({ symbol: 'AAPL', purchaseDate: '2023-01-01', saleDate: '2026-10-23', investmentAmount: 300000 }),
      fxRateMode: 'auto' as const,
      createdAt: '2026-10-23T09:00:00',
    }
    renderPanel({ historyData: [simple], historyTotalPages: 1 })

    expect(screen.getByText('단순')).toBeInTheDocument()
    expect(screen.getByText('(2023-01-01 ~ 2026-10-23)')).toBeInTheDocument()
  })

  it('조건부 기록은 옛 칸(투자 모드 · 총 예산)이든 새 칸(회당 금액 · 예산 · 최대 횟수)이든 조건부로 보인다', () => {
    const record = (backtestId: string, params: object) => ({
      backtestId,
      userId: 'u',
      backtestType: 'STRATEGY_SIMULATION' as const,
      requestParams: JSON.stringify({ symbol: 'AAPL', startDate: '2023-01-01', endDate: '2026-10-23', ...params }),
      fxRateMode: 'auto' as const,
      createdAt: '2026-10-23T09:00:00',
    })
    const old = record('1', { investmentMode: 'TOTAL_BUDGET', totalInvestment: 1000000, amountPerPurchase: 100000, dropPercentage: 0.05 })
    const current = record('2', { amountPerPurchase: 100000, maxPurchases: 5, dropPercentage: 0.05 })
    renderPanel({ historyData: [old, current], historyTotalPages: 1 })

    expect(screen.getAllByText('조건부')).toHaveLength(2)
  })

  it('적립식 기록은 옛 칸(월 투자금 · 투자일)이든 새 칸(회당 금액 · 주기 · 첫 매수일)이든 적립식으로 보인다', () => {
    const record = (backtestId: string, params: object) => ({
      backtestId,
      userId: 'u',
      backtestType: 'STRATEGY_SIMULATION' as const,
      requestParams: JSON.stringify({ symbol: 'AAPL', startDate: '2023-01-01', endDate: '2026-10-23', ...params }),
      fxRateMode: 'auto' as const,
      createdAt: '2026-10-23T09:00:00',
    })
    const old = record('1', { monthlyAmount: 100000, purchaseDay: 15, investmentInterval: 1 })
    const weekly = record('2', { amountPerPurchase: 100000, frequency: 'WEEKLY', firstPurchaseDate: '2023-01-04' })
    const monthly = record('3', { amountPerPurchase: 100000, frequency: 'MONTHLY', purchaseDay: 31, totalInvestmentLimit: 1000000 })
    renderPanel({ historyData: [old, weekly, monthly], historyTotalPages: 1 })

    expect(screen.getAllByText('적립식')).toHaveLength(3)
    expect(screen.queryByText('조건부')).toBeNull()
  })

  it('이동평균 교차 기록은 짧은 · 긴 기간 칸으로 이동평균 교차로 보인다', () => {
    const maCross = {
      backtestId: '1',
      userId: 'u',
      backtestType: 'STRATEGY_SIMULATION' as const,
      requestParams: JSON.stringify({
        symbol: 'AAPL',
        startDate: '2023-01-01',
        endDate: '2026-10-23',
        investmentAmount: 1000000,
        shortWindow: 20,
        longWindow: 60,
        executionTiming: 'NEXT_DAY_OPEN',
      }),
      fxRateMode: 'auto' as const,
      createdAt: '2026-10-23T09:00:00',
    }
    renderPanel({ historyData: [maCross], historyTotalPages: 1 })

    expect(screen.getByText('이동평균 교차')).toBeInTheDocument()
    expect(screen.queryByText('단순')).toBeNull()
  })

  it('신호 난 날 종가로 체결한 이동평균 기록은 전략 타입 뒤에 체결 시점을, 포트폴리오 기록은 그 줄 수를 잇는다', () => {
    const record = (backtestId: string, params: object) => ({
      backtestId,
      userId: 'u',
      backtestType: 'STRATEGY_SIMULATION' as const,
      requestParams: JSON.stringify(params),
      fxRateMode: 'auto' as const,
      createdAt: '2026-11-12T09:00:00',
    })
    renderPanel({
      historyData: [
        record('1', { symbol: 'AAPL', startDate: '2023-01-01', shortWindow: 20, longWindow: 60, executionTiming: 'NEXT_DAY_OPEN' }),
        record('2', { symbol: 'SPY', startDate: '2023-01-01', bandWindow: 200, executionTiming: 'SAME_DAY_CLOSE' }),
        record('3', {
          startDate: '2023-01-01',
          assets: [
            { symbol: 'QQQ', strategy: { type: 'MA_CROSS', executionTiming: 'NEXT_DAY_OPEN' } },
            { symbol: 'SPY', strategy: { type: 'MA_BAND' } },
            { symbol: 'TLT', strategy: { type: 'DCA' } },
            { symbol: 'GLD' },
          ],
        }),
        record('4', { symbol: 'QQQ', startDate: '2023-01-01', shortWindow: 5, longWindow: 20 }),
        record('5', { symbol: 'TLT', startDate: '2023-01-01', monthlyAmount: 100000 }),
      ],
      historyTotalPages: 1,
    })

    expect(screen.getByText('이동평균 교차')).toBeInTheDocument()
    expect(screen.getByText('이동평균 밴드 · 신호 난 날 종가')).toBeInTheDocument()
    expect(screen.getByText('포트폴리오 · 1개 신호 난 날 종가')).toBeInTheDocument()
    expect(screen.getByText('이동평균 교차 · 신호 난 날 종가')).toBeInTheDocument()
    expect(screen.getByText('적립식')).toBeInTheDocument()
  })

  it('밴드 기록은 평균 기간 칸으로 이동평균 교차보다 먼저 이동평균 밴드로 보인다', () => {
    const band = (id: string, params: object) => ({
      backtestId: id,
      userId: 'u',
      backtestType: 'STRATEGY_SIMULATION' as const,
      requestParams: JSON.stringify({ symbol: 'SPY', startDate: '2015-01-01', endDate: '2024-12-31', investmentAmount: 1000000, ...params }),
      fxRateMode: 'auto' as const,
      createdAt: '2026-11-12T09:00:00',
    })
    renderPanel({
      historyData: [band('1', { bandWindow: 200, upperRate: 0.025, lowerRate: 0.025, executionTiming: 'NEXT_DAY_OPEN' }), band('2', { bandWindow: 100, shortWindow: 20, executionTiming: 'NEXT_DAY_OPEN' })],
      historyTotalPages: 1,
    })

    expect(screen.getAllByText('이동평균 밴드')).toHaveLength(2)
    expect(screen.queryByText('이동평균 교차')).toBeNull()
  })

  it('포트폴리오 기록은 종목 줄로 다른 전략보다 먼저 포트폴리오로 보이고, 종목 칸에 줄 종목을 잇는다', () => {
    const portfolio = {
      backtestId: '1',
      userId: 'u',
      backtestType: 'STRATEGY_SIMULATION' as const,
      requestParams: JSON.stringify({
        startDate: '2020-01-01',
        endDate: '2024-12-31',
        assets: [{ symbol: 'SPY', amount: 6000000 }, { symbol: 'QQQ', amount: 4000000 }, { amount: 1 }],
        method: 'DCA',
        frequency: 'MONTHLY',
      }),
      fxRateMode: 'auto' as const,
      createdAt: '2026-11-13T09:00:00',
    }
    renderPanel({ historyData: [portfolio], historyTotalPages: 1 })

    expect(screen.getByText('포트폴리오')).toBeInTheDocument()
    expect(screen.queryByText('적립식')).toBeNull()
    expect(screen.getByText('SPY,QQQ')).toBeInTheDocument()
    expect(screen.getByText('(2020-01-01 ~ 2024-12-31)')).toBeInTheDocument()
  })

  it('모드가 남은 기록은 설정 불러오기로 되돌린 설정을 넘기고, 모드가 없는 옛 기록에는 단추가 없다', async () => {
    const record = (backtestId: string, backtestMode: string | undefined) => ({
      backtestId,
      userId: 'u',
      backtestType: 'STRATEGY_SIMULATION' as const,
      backtestMode,
      requestParams: JSON.stringify({ symbol: 'AAPL', startDate: '2024-01-02', endDate: '2024-06-28', investmentAmount: 3000000, shortWindow: 10, longWindow: 50 }),
      fxRateMode: 'auto' as const,
      createdAt: '2026-10-23T09:00:00',
    })
    const onLoadSettings = vi.fn()
    renderPanel({ historyData: [record('1', 'MA_CROSS'), record('2', undefined)], historyTotalPages: 1, onLoadSettings })

    const buttons = screen.getAllByRole('button', { name: '설정 불러오기' })
    expect(buttons).toHaveLength(1)
    await userEvent.click(buttons[0])
    expect(onLoadSettings).toHaveBeenCalledWith(expect.objectContaining({ mode: 'ma-cross', symbol: 'AAPL' }))
  })

  describe('결과 열 · 정렬 · 비교', () => {
    const record = (id: number, createdAt: string, extra: object) => ({
      id,
      userId: 'u',
      backtestType: 'STRATEGY_SIMULATION' as const,
      backtestMode: 'MA_CROSS' as const,
      requestParams: JSON.stringify({ symbol: 'QQQ', shortWindow: id * 10, longWindow: 60 }),
      fxRateMode: 'auto' as const,
      createdAt,
      ...extra,
    })
    const data = [
      record(1, '2026-12-01T09:00:00', { totalReturnPercent: 12.5, mdd: -30.1, source: 'recommend' }),
      record(2, '2026-12-02T09:00:00', { totalReturnPercent: 40, mdd: -8 }),
      record(3, '2026-12-03T09:00:00', {}),
    ]
    const bodyRows = () => screen.getAllByRole('row').slice(1)

    it('수익률 · MDD 열을 보이고 옛 기록은 빈 표시, AI 추천에서 온 기록은 표시를 단다', () => {
      renderPanel({ historyData: data, historyTotalPages: 1 })

      const rows = bodyRows()
      expect(rows[0]).toHaveTextContent('--')
      expect(rows[2]).toHaveTextContent('+12.50%')
      expect(rows[2]).toHaveTextContent('-30.10%')
      expect(rows[2]).toHaveTextContent('AI 추천')
    })

    it('수익률 높은 순으로 바꾸면 값이 없는 기록이 끝으로 간다', async () => {
      renderPanel({ historyData: data, historyTotalPages: 1 })

      await userEvent.selectOptions(screen.getByLabelText('정렬'), 'return')

      const rows = bodyRows()
      expect(rows[0]).toHaveTextContent('+40.00%')
      expect(rows[1]).toHaveTextContent('+12.50%')
    })

    it('여러 쪽이면 정렬이 이 쪽 안에서만 된다고 적고, 최근 순이거나 한 쪽뿐이면 적지 않는다', async () => {
      const { unmount } = renderPanel({ historyData: data, historyTotalPages: 2 })
      expect(screen.queryByText('이 쪽 안에서만 정렬')).toBeNull()
      await userEvent.selectOptions(screen.getByLabelText(/정렬/), 'mdd')
      expect(screen.getByText('이 쪽 안에서만 정렬')).toBeInTheDocument()
      unmount()

      renderPanel({ historyData: data, historyTotalPages: 1 })
      await userEvent.selectOptions(screen.getByLabelText(/정렬/), 'mdd')
      expect(screen.queryByText('이 쪽 안에서만 정렬')).toBeNull()
    })

    it('다른 쪽으로 넘겨도 앞쪽에서 고른 기록과 비교하고, 닫으면 다시 고를 수 있다', async () => {
      const panel = (historyData: typeof data, historyPage: number) => (
        <BacktestHistoryPanel historyData={historyData} historyLoading={false} isAuthenticated historyPage={historyPage}
          setHistoryPage={vi.fn()} historyTotalPages={2} />
      )
      const { rerender } = render(panel(data.slice(0, 2), 0))
      const boxes = screen.getAllByRole('checkbox')
      await userEvent.click(boxes[0])
      await userEvent.click(boxes[1])

      rerender(panel(data.slice(2), 1))

      expect(screen.getByRole('region', { name: '두 기록 비교' })).toHaveTextContent('수익률(세금 떼기 전)+40.00%+12.50%')
      expect(screen.getByRole('checkbox')).toBeDisabled()
      await userEvent.click(screen.getByRole('button', { name: /닫기/ }))
      expect(screen.getByRole('checkbox')).toBeEnabled()
    })

    it('두 기록을 고르면 결과와 다른 설정 칸을 나란히 보이고, 셋째는 고를 수 없다', async () => {
      renderPanel({ historyData: data, historyTotalPages: 1 })
      const boxes = screen.getAllByRole('checkbox')

      await userEvent.click(boxes[2])
      await userEvent.click(boxes[1])

      const compare = screen.getByRole('region', { name: '두 기록 비교' })
      expect(compare).toHaveTextContent('짧은 기간1020')
      expect(compare).toHaveTextContent('수익률(세금 떼기 전)+12.50%+40.00%')
      expect(boxes[0]).toBeDisabled()
    })
  })
})
