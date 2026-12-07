import { describe, it, expect, vi, beforeEach, afterEach } from 'vitest'
import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { AxiosError, type AxiosResponse } from 'axios'
import { tradeAdminApi } from '@services/adminApi'
import { notify } from '@/components/common/notify'
import DividendReconcileSection from './DividendReconcileSection'

vi.mock('@services/adminApi', () => ({
  tradeAdminApi: { reconcileDividends: vi.fn() },
}))

beforeEach(() => {
  vi.clearAllMocks()
  vi.spyOn(notify, 'confirm').mockResolvedValue(true)
})
afterEach(() => vi.restoreAllMocks())

describe('DividendReconcileSection', () => {
  it('확인을 받고 전체 재계산을 요청한 뒤 요청한 자리 수를 보인다', async () => {
    vi.mocked(tradeAdminApi.reconcileDividends).mockResolvedValue({ requested: 8 })
    render(<DividendReconcileSection />)

    await userEvent.click(screen.getByRole('button', { name: '배당 몫 전체 재계산' }))

    expect(notify.confirm).toHaveBeenCalled()
    expect(tradeAdminApi.reconcileDividends).toHaveBeenCalledTimes(1)
    expect(await screen.findByText('재계산 요청 8곳')).toBeInTheDocument()
  })

  it('확인을 취소하면 요청하지 않는다', async () => {
    vi.mocked(notify.confirm).mockResolvedValue(false)
    render(<DividendReconcileSection />)

    await userEvent.click(screen.getByRole('button', { name: '배당 몫 전체 재계산' }))

    expect(tradeAdminApi.reconcileDividends).not.toHaveBeenCalled()
  })

  it('실패하면 서버 문구를 보인다', async () => {
    const err = new AxiosError('fail', 'ERR', undefined, undefined, {
      status: 500, data: { detail: '거래 서비스에 닿지 못했습니다' },
    } as AxiosResponse)
    vi.mocked(tradeAdminApi.reconcileDividends).mockRejectedValue(err)
    render(<DividendReconcileSection />)

    await userEvent.click(screen.getByRole('button', { name: '배당 몫 전체 재계산' }))

    expect(await screen.findByText('거래 서비스에 닿지 못했습니다')).toBeInTheDocument()
  })
})
