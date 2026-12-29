import { QueryClient } from '@tanstack/react-query'
import { describe, expect, it } from 'vitest'
import { queryKeys, refreshAfterSettlement } from './queryKeys'

describe('refreshAfterSettlement', () => {
  it('정산 뒤 거래 화면 계좌 고르기가 쓰는 계좌 목록도 다시 받게 한다', () => {
    const client = new QueryClient()
    const list = [...queryKeys.accounts.all, 'list']
    client.setQueryData(list, [])

    refreshAfterSettlement(client)

    expect(client.getQueryState(list)?.isInvalidated).toBe(true)
  })
})
