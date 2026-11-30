import { describe, it, expect } from 'vitest'
import { act, renderHook } from '@testing-library/react'
import { useExecutionTiming } from './useExecutionTiming'

describe('useExecutionTiming', () => {
  it('기본은 다음 거래일 시가, 고른 값을 요약 글 · 직전 설정에 싣고 되살리며 고를 수 없는 값은 다음 거래일 시가로', () => {
    const { result } = renderHook(() => useExecutionTiming())
    expect(result.current.timing).toBe('NEXT_DAY_OPEN')
    expect(result.current.text).toBe('')

    act(() => result.current.field.onChange('SAME_DAY_CLOSE'))
    expect(result.current.saved).toEqual({ executionTiming: 'SAME_DAY_CLOSE' })
    expect(result.current.text).toBe('신호 난 날 종가에 체결')

    act(() => result.current.load({ executionTiming: 'OPEN' }))
    expect(result.current.timing).toBe('NEXT_DAY_OPEN')
    act(() => result.current.load({ executionTiming: 'SAME_DAY_CLOSE' }))
    expect(result.current.timing).toBe('SAME_DAY_CLOSE')
  })
})
