import { describe, it, expect, vi, beforeEach, afterEach } from 'vitest'
import { render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { AxiosError, type AxiosResponse } from 'axios'
import { tradeAdminApi, type PayoutDiff } from '@services/adminApi'
import { notify } from '@/components/common/notify'
import DividendReconcileSection from './DividendReconcileSection'

vi.mock('@services/adminApi', () => ({
  tradeAdminApi: { reconcileDividends: vi.fn(), getPayoutDiff: vi.fn() },
}))

const diff = (accountId: number, delta: number): PayoutDiff => ({
  userId: `user-${accountId}`, accountId, settled: 10, target: 10 + delta, delta, differingRows: 2,
})

// 테스트에서는 짧게 기다림
const FAST = { pollMs: 5, waitMs: 40 }

beforeEach(() => {
  vi.clearAllMocks()
  vi.spyOn(notify, 'confirm').mockResolvedValue(true)
  vi.mocked(tradeAdminApi.getPayoutDiff).mockResolvedValue([])
  vi.mocked(tradeAdminApi.reconcileDividends).mockResolvedValue({ requested: 8 })
})
afterEach(() => vi.restoreAllMocks())

const clickReconcile = () => userEvent.click(screen.getByRole('button', { name: '배당 몫 전체 재계산' }))

describe('DividendReconcileSection', () => {
  it('열면 배당 몫이 다른 계좌와 차이를 보인다', async () => {
    vi.mocked(tradeAdminApi.getPayoutDiff).mockResolvedValue([diff(11, 1.5)])
    render(<DividendReconcileSection {...FAST} />)

    expect(await screen.findByText('배당 몫이 다른 계좌 1곳')).toBeInTheDocument()
    const row = screen.getByRole('row', { name: /11/ })
    expect(within(row).getByText('1.5')).toBeInTheDocument()
  })

  it('다른 계좌가 없으면 모두 맞다고 보인다', async () => {
    render(<DividendReconcileSection {...FAST} />)

    expect(await screen.findByText('배당 몫이 모두 맞습니다')).toBeInTheDocument()
  })

  it('재계산을 누르면 맞춰질 때까지 다시 조회하며 도는 표시를 보이고, 맞춰지면 끝났다고 보인다', async () => {
    vi.mocked(tradeAdminApi.getPayoutDiff)
      .mockResolvedValueOnce([diff(11, 1.5), diff(12, -0.5)])
      .mockResolvedValueOnce([diff(11, 1.5)])
      .mockResolvedValue([])
    render(<DividendReconcileSection {...FAST} />)
    await screen.findByText('배당 몫이 다른 계좌 2곳')

    await clickReconcile()

    expect(notify.confirm).toHaveBeenCalled()
    expect(tradeAdminApi.reconcileDividends).toHaveBeenCalledTimes(1)
    expect(await screen.findByText('재계산 끝 · 8곳을 다시 계산해 배당 몫이 모두 맞습니다')).toBeInTheDocument()
    expect(tradeAdminApi.getPayoutDiff).toHaveBeenCalledTimes(3)
    expect(screen.queryByRole('status')).not.toBeInTheDocument()
  })

  it('기다리는 동안 도는 표시를 보이고 단추를 막는다', async () => {
    vi.mocked(tradeAdminApi.getPayoutDiff).mockResolvedValueOnce([]).mockReturnValue(new Promise(() => {}))
    render(<DividendReconcileSection {...FAST} />)
    await screen.findByText('배당 몫이 모두 맞습니다')

    await clickReconcile()

    expect(await screen.findByRole('status')).toBeInTheDocument()
    expect(screen.getByText('재계산 요청 8곳 · 맞춰지기를 기다리는 중')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: '배당 몫 전체 재계산' })).toBeDisabled()
  })

  it('기다리는 시간이 지나도 남은 계좌가 있으면 그 계좌를 보인다', async () => {
    vi.mocked(tradeAdminApi.getPayoutDiff).mockResolvedValue([diff(11, 1.5)])
    render(<DividendReconcileSection {...FAST} />)
    await screen.findByText('배당 몫이 다른 계좌 1곳')

    await clickReconcile()

    expect(await screen.findByText('재계산 요청 8곳 · 아직 배당 몫이 다른 계좌 1곳')).toBeInTheDocument()
    expect(screen.getByRole('row', { name: /11/ })).toBeInTheDocument()
    expect(screen.getByRole('button', { name: '배당 몫 전체 재계산' })).toBeEnabled()
  })

  it('확인을 취소하면 요청하지 않는다', async () => {
    vi.mocked(notify.confirm).mockResolvedValue(false)
    render(<DividendReconcileSection {...FAST} />)

    await clickReconcile()

    expect(tradeAdminApi.reconcileDividends).not.toHaveBeenCalled()
  })

  it('요청이 실패하면 서버 문구를 보인다', async () => {
    const err = new AxiosError('fail', 'ERR', undefined, undefined, {
      status: 500, data: { detail: '거래 서비스에 닿지 못했습니다' },
    } as AxiosResponse)
    vi.mocked(tradeAdminApi.reconcileDividends).mockRejectedValue(err)
    render(<DividendReconcileSection {...FAST} />)

    await clickReconcile()

    expect(await screen.findByText('거래 서비스에 닿지 못했습니다')).toBeInTheDocument()
  })

  it('차이를 못 불러오면 문구를 보인다', async () => {
    vi.mocked(tradeAdminApi.getPayoutDiff).mockRejectedValue(new Error('down'))
    render(<DividendReconcileSection {...FAST} />)

    expect(await screen.findByText('배당 몫 차이를 불러오지 못했습니다.')).toBeInTheDocument()
  })
})
