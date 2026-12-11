import { describe, it, expect } from 'vitest'
import { isRecord } from './isRecord'

describe('isRecord', () => {
  it('배열 · null · 글 · 숫자는 아니고 일반 객체만 맞다', () => {
    expect(isRecord({ a: 1 })).toBe(true)
    expect(isRecord({})).toBe(true)
    expect(isRecord([])).toBe(false)
    expect(isRecord(null)).toBe(false)
    expect(isRecord('x')).toBe(false)
    expect(isRecord(1)).toBe(false)
  })
})
