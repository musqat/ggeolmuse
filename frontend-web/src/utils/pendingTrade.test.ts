import { describe, it, expect, vi } from 'vitest'
import { followPendingTrade } from './pendingTrade'

const trade = (status: 'PENDING' | 'COMPLETED' | 'CANCELLED') => ({ id: 7, status }) as never
const noWait = () => Promise.resolve()

describe('followPendingTrade', () => {
  it('대기가 끝나면 그 체결을 돌려주고 더 묻지 않는다', async () => {
    const fetch = vi.fn().mockResolvedValueOnce(trade('PENDING')).mockResolvedValueOnce(trade('COMPLETED'))

    const result = await followPendingTrade(fetch, { wait: noWait })

    expect(result).toMatchObject({ status: 'COMPLETED' })
    expect(fetch).toHaveBeenCalledTimes(2)
  })

  it('정한 횟수 동안 대기면 마지막에 본 대기 체결을, 조회가 실패한 회차는 건너뛰고 다음 회차에 다시 묻는다', async () => {
    const fetch = vi.fn().mockRejectedValueOnce(new Error('네트워크')).mockResolvedValue(trade('PENDING'))

    const result = await followPendingTrade(fetch, { tries: 3, wait: noWait })

    expect(result).toMatchObject({ status: 'PENDING' })
    expect(fetch).toHaveBeenCalledTimes(3)
  })

  it('한 번도 못 받으면 null', async () => {
    const fetch = vi.fn().mockRejectedValue(new Error('네트워크'))

    expect(await followPendingTrade(fetch, { tries: 2, wait: noWait })).toBeNull()
  })

  it('회차마다 기다린 뒤 묻는다', async () => {
    const order: string[] = []
    const fetch = vi.fn(async () => {
      order.push('fetch')
      return trade('COMPLETED')
    })

    await followPendingTrade(fetch, { intervalMs: 1000, wait: async (ms) => void order.push(`wait ${ms}`) })

    expect(order).toEqual(['wait 1000', 'fetch'])
  })
})
