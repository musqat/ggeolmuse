import { describe, it, expect, vi, beforeEach } from 'vitest'
import { render, screen } from '@testing-library/react'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { backtestApi, type MaSensitivityCell } from '../../../services/api'
import { SensitivityGrid } from './SensitivityGrid'

vi.mock('../../../services/api', () => ({ backtestApi: { runMaCrossSensitivity: vi.fn() } }))

const REQUEST = { symbol: 'QQQ', startDate: '2020-01-01', endDate: '2024-12-31', investmentAmount: 10_000_000, shortWindow: 20, longWindow: 60 }

const cell = (shortWindow: number, longWindow: number, extra: Partial<MaSensitivityCell>): MaSensitivityCell => ({
  shortWindow,
  longWindow,
  available: true,
  totalReturnPercent: null,
  cagr: null,
  mdd: null,
  sharpe: null,
  cycles: null,
  rank: null,
  selected: false,
  ...extra,
})

const renderGrid = () =>
  render(
    <QueryClientProvider client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}>
      <SensitivityGrid request={REQUEST} />
    </QueryClientProvider>,
  )

describe('SensitivityGrid', () => {
  beforeEach(() => vi.mocked(backtestApi.runMaCrossSensitivity).mockReset())

  it('고른 기간 주변 후보로 한 번 부르고, 칸마다 수익률 · 낙폭 · 순위와 고른 칸 순위를 보인다', async () => {
    vi.mocked(backtestApi.runMaCrossSensitivity).mockResolvedValue({
      data: {
        shortWindows: [10, 20],
        longWindows: [60],
        cells: [
          cell(10, 60, { totalReturnPercent: 30, mdd: -12, rank: 1 }),
          cell(20, 60, { totalReturnPercent: 12.5, mdd: -20.1, rank: 2, selected: true }),
        ],
        selectedRank: 2,
      },
    } as never)

    renderGrid()

    expect(await screen.findByLabelText('20일 · 60일')).toHaveTextContent('+12.50%-20.10% · 2위')
    expect(screen.getByText(/2칸 가운데 2위/)).toBeInTheDocument()
    expect(vi.mocked(backtestApi.runMaCrossSensitivity).mock.calls[0][0]).toEqual({
      strategy: REQUEST,
      shortWindows: [10, 15, 20, 30, 40],
      longWindows: [30, 45, 60, 90, 120],
    })
  })

  it('짧은 기간이 긴 기간 이상인 칸은 빈 칸으로 둔다', async () => {
    vi.mocked(backtestApi.runMaCrossSensitivity).mockResolvedValue({
      data: {
        shortWindows: [40],
        longWindows: [30],
        cells: [cell(40, 30, { available: false })],
        selectedRank: null,
      },
    } as never)

    renderGrid()

    expect(await screen.findByLabelText('실행하지 않음')).toBeEmptyDOMElement()
  })

  it('계산을 못 하면 오류 한 줄을 보인다', async () => {
    vi.mocked(backtestApi.runMaCrossSensitivity).mockRejectedValueOnce(new Error(''))

    renderGrid()

    expect(await screen.findByRole('alert')).toHaveTextContent('기간 민감도를 계산하지 못했습니다.')
  })
})
