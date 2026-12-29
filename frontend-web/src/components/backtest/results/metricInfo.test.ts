import { describe, it, expect } from 'vitest'
import { metricLines, metricText, RELATIVE, RETURN_AND_RISK, RETURN_FOR_RISK } from './metricInfo'

const metric = (label: string) => [...RETURN_AND_RISK, ...RETURN_FOR_RISK].find((info) => info.label === label)!
const relative = (label: string) => RELATIVE.find((info) => info.label === label)!

describe('지표 설명', () => {
  it('뜻 다음 줄에 이 결과의 값과 풀이를 둔다', () => {
    expect(metricLines(metric('변동성(연)'), { volatility: 18.4 })).toEqual([
      '가격이 평소 얼마나 크게 오르내리는지. 낮을수록 안정적',
      '18.40%: 3년 가운데 2년쯤은 평균에서 위아래 18.40% 안에서 움직이는 정도',
    ])
  })

  it('값이 없으면 뜻만 두고 표에는 - 로 보인다', () => {
    expect(metricLines(metric('칼마 비율'), null)).toHaveLength(1)
    expect(metricText(metric('칼마 비율'), { calmar: null })).toBe('-')
  })

  it.each([
    ['샤프 비율', { sharpe: 1.2 }, '오르내린 폭보다 수익이 커서 좋은 편'],
    ['샤프 비율', { sharpe: 0.6 }, '수익에 비해 오르내린 폭이 큼'],
    ['샤프 비율', { sharpe: -0.1 }, '연 3% 이자보다 못 벌었음'],
    ['소르티노 비율', { sortino: 1.1 }, '떨어진 폭보다 수익이 큼'],
    ['칼마 비율', { calmar: 0.43 }, '가장 크게 떨어진 폭의 43%를 1년에 벌었음'],
    ['칼마 비율', { calmar: -0.2 }, '1년 평균이 손실'],
    ['연평균', { cagr: -2 }, '해마다 평균 2.00%씩 줄어든 셈'],
    ['최대 낙폭', { mdd: -28.1 }, '가장 나쁠 때 28.10% 떨어졌음'],
    ['최대 낙폭', { mdd: 0 }, '기간 중 떨어진 적이 없음'],
    ['가장 긴 낙폭 기간', { longestDrawdownDays: 45 }, '길게는 45일 동안 가장 높았던 값보다 낮았음'],
    ['가장 긴 낙폭 기간', { longestDrawdownDays: 410 }, '길게는 약 13개월 동안 가장 높았던 값보다 낮았음'],
    ['가장 긴 낙폭 기간', { longestDrawdownDays: 900 }, '길게는 약 2.5년 동안 가장 높았던 값보다 낮았음'],
  ])('%s %o 는 "%s"', (label, metrics, reading) => {
    expect(metricLines(metric(label), metrics)[1]).toContain(reading)
  })

  it.each([
    ['베타', { beta: 1.12 }, '지수가 1% 오르면 평균 1.12% 오르는 편'],
    ['베타', { beta: -0.3 }, '지수가 1% 오르면 평균 0.30% 내리는 편'],
    ['알파(연)', { alpha: -1.5 }, '지수를 따라 움직인 몫보다 1년에 1.50% 낮은 편'],
    ['상관계수', { correlation: 0.84 }, '지수와 거의 같은 방향으로 움직였음'],
    ['상관계수', { correlation: 0.1 }, '지수와 거의 따로 움직였음'],
    ['상관계수', { correlation: -0.6 }, '지수와 반대로 움직인 편'],
    ['정보 비율', { informationRatio: 0.6 }, '지수를 앞선 몫이 다르게 움직인 폭에 비해 큰 편'],
    ['정보 비율', { informationRatio: 0.1 }, '지수를 앞선 몫이 다르게 움직인 폭에 비해 작음'],
    ['정보 비율', { informationRatio: -0.2 }, '지수보다 못한 편'],
  ])('%s %o 는 "%s"', (label, metrics, reading) => {
    expect(metricLines(relative(label), metrics)[1]).toContain(reading)
  })
})
