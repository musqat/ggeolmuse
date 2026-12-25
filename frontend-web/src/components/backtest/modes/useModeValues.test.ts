import { describe, it, expect } from 'vitest'
import { act, renderHook } from '@testing-library/react'
import { useModeValues } from './useModeValues'
import { pickValues } from '../settings/snapshot'

const DEFAULTS = { amount: '100', count: '1', open: false }
const setup = () => renderHook(() => useModeValues(DEFAULTS, (saved) => pickValues(DEFAULTS, saved))).result

describe('useModeValues', () => {
  it('기본값에서 시작하고 고친 칸만 바꾼다', () => {
    const mode = setup()
    expect(mode.current.values).toEqual(DEFAULTS)

    act(() => mode.current.on('amount')('300'))

    expect(mode.current.values).toEqual({ amount: '300', count: '1', open: false })
  })

  it('한 번에 이어서 바꾼 칸은 모두 남는다', () => {
    const mode = setup()

    act(() => {
      mode.current.on('amount')('300')
      mode.current.update((prev) => ({ count: `${prev.amount}0` }))
      mode.current.on('open')(true)
    })

    expect(mode.current.values).toEqual({ amount: '300', count: '3000', open: true })
  })

  it('저장한 값을 부르면 저장에 없는 칸은 기본값이다', () => {
    const mode = setup()
    act(() => mode.current.on('count')('9'))

    act(() => mode.current.load({ amount: '500' }))

    expect(mode.current.values).toEqual({ amount: '500', count: '1', open: false })
  })
})
