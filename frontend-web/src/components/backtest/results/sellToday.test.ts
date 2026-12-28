import { describe, it, expect } from 'vitest'
import { indexGap, spanText } from './sellToday'
import { sellToday } from '../../../test/sellToday'

describe('spanText', () => {
  it.each([
    ['2020-01-02', '2025-01-02', '5년'],
    ['2020-01-02', '2025-01-01', '4년 11개월'],
    ['2023-06-30', '2024-12-30', '1년 6개월'],
    ['2024-01-15', '2024-09-20', '8개월'],
    ['2024-01-15', '2024-02-10', '26일'],
  ])('%s 부터 %s 까지는 %s', (start, end, text) => {
    expect(spanText(start, end)).toBe(text)
  })
})

describe('indexGap', () => {
  it('둘 다 연평균이 있으면 연평균 차', () => {
    const gap = indexGap(sellToday)

    expect(gap?.gap).toBeCloseTo(2.47)
    expect(gap).toMatchObject({ yearly: true, note: 'S&P 500 연 +8.60%' })
  })

  it('1년 미만이라 연평균이 없으면 같은 기간 수익률 차', () => {
    const short = { ...sellToday, cagr: null, returnPercent: 4, index: { ...sellToday.index!, cagr: null, returnPercent: 6.5 } }

    expect(indexGap(short)).toEqual({ gap: -2.5, yearly: false, note: 'S&P 500 같은 기간 +6.50%' })
  })

  it('지수 결과가 없으면 null', () => {
    expect(indexGap({ ...sellToday, index: null })).toBeNull()
  })
})
