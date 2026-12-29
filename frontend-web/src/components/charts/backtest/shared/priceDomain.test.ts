import { describe, it, expect } from 'vitest'
import { priceDomain } from './priceDomain'

describe('priceDomain 주가 축 범위', () => {
  it('값 차이의 10% 를 위아래 여백으로 두고 정수로 넓힌다(값싼 종목도 선이 바닥에 붙지 않음)', () => {
    expect(priceDomain([10, 12, 14])).toEqual([9, 15])
    expect(priceDomain([470.1, 490.2])).toEqual([468, 493])
  })

  it('값 차이가 큰 비교에서도 아래 끝은 0 보다 내려가지 않는다', () => {
    expect(priceDomain([5, 300])).toEqual([0, 330])
  })

  it('축 폭이 4 보다 좁으면 정수로 자르지 않고 폭에 맞는 자리까지만 넓힌다', () => {
    expect(priceDomain([0.03, 0.04])).toEqual([0.029, 0.041])
    expect(priceDomain([2.5, 3])).toEqual([2.45, 3.05])
  })

  it('값이 하나뿐이면 그 값의 5% 를 여백으로, 값이 없으면 0 ~ 100', () => {
    expect(priceDomain([100, 100])).toEqual([95, 105])
    expect(priceDomain([])).toEqual([0, 100])
  })
})
