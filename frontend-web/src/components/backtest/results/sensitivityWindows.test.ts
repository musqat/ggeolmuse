import { describe, it, expect } from 'vitest'
import { heatClass, windowCandidates } from './sensitivityWindows'

describe('windowCandidates', () => {
  it('고른 기간의 반 · 4분의 3 · 그대로 · 1.5배 · 2배를 반올림한 오름차순', () => {
    expect(windowCandidates(20)).toEqual([10, 15, 20, 30, 40])
  })

  it('2 ~ 250 안으로 자르고 겹친 값은 하나만', () => {
    expect(windowCandidates(3)).toEqual([2, 3, 5, 6])
    expect(windowCandidates(200)).toEqual([100, 150, 200, 250])
  })
})

describe('heatClass', () => {
  it('가장 큰 칸 대비 크기로 세 단계, 부호로 색', () => {
    expect(heatClass(30, 30)).toBe('bg-gain/40')
    expect(heatClass(-5, 30)).toBe('bg-loss/10')
    expect(heatClass(15, 30)).toBe('bg-gain/25')
  })

  it('0 · 값 없음은 색 없음', () => {
    expect(heatClass(0, 30)).toBe('')
    expect(heatClass(null, 30)).toBe('')
  })
})
