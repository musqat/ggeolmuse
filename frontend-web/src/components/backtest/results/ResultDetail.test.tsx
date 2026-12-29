import { describe, it, expect } from 'vitest'
import { render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { ResultDetail } from './ResultDetail'
import { sellToday } from '../../../test/sellToday'

const metricsKrw = { cagr: 12, mdd: -28.1, volatility: 18.4, sharpe: 0.61, sortino: 0.9, calmar: 0.43, longestDrawdownDays: 420 }
const metricsUsd = { cagr: 10, mdd: -30.2, volatility: 20.1, sharpe: 0.5, sortino: 0.7, calmar: 0.33, longestDrawdownDays: 510 }
const result = { sellToday, metricsKrw, metricsUsd }
const cells = (name: RegExp) => within(screen.getByRole('row', { name })).getAllByRole('cell').map((cell) => cell.textContent)
const value = (label: string) => screen.getByText(label).nextElementSibling

const open = () => userEvent.click(screen.getByText('자세히'))

describe('ResultDetail', () => {
  it('접힌 채 제목 옆에 변동성 · 샤프를 보인다', () => {
    render(<ResultDetail result={result} currency="KRW" />)

    expect(screen.getByText('자세히').closest('details')).not.toHaveAttribute('open')
    expect(screen.getByText('· 변동성 18.40% · 샤프 0.61')).toBeInTheDocument()
  })

  it('수익 분해는 넣은 돈에 주가 · 배당 · 환율을 더하고 비용 · 양도세를 빼 손에 쥐는 돈이 된다', async () => {
    render(<ResultDetail result={result} currency="KRW" />)
    await open()

    expect(value('넣은 돈')).toHaveTextContent('₩10,000,000')
    expect(value('주가')).toHaveTextContent('+₩6,608,000')
    expect(value('배당(배당세 뺌)')).toHaveTextContent('+₩310,000')
    expect(value('환율')).toHaveTextContent('+₩900,000')
    expect(value('매매 비용(수수료 · 슬리피지)')).toHaveTextContent('-₩76,000')
    expect(screen.getByText('양도세', { selector: 'span' }).nextElementSibling).toHaveTextContent('-₩842,000')
    expect(value('손에 쥐는 돈')).toHaveTextContent('₩16,900,000')
    const { priceKrw, dividendKrw, fxKrw, costKrw, taxKrw } = sellToday.breakdown
    expect(sellToday.investedKrw + priceKrw + dividendKrw + fxKrw - costKrw - taxKrw).toBe(sellToday.amountKrw)
  })

  it('위험 표는 내 결과와 S&P 500 두 열이고 원화 연평균은 세금 뗀 뒤 값이다', async () => {
    render(<ResultDetail result={result} currency="KRW" />)
    await open()

    expect(screen.getByRole('columnheader', { name: 'S&P 500' })).toBeInTheDocument()
    expect(cells(/^연평균/)).toEqual(['+11.07%', '+8.60%'])
    expect(cells(/^최대 낙폭/)).toEqual(['-28.10%', '-22.40%'])
    expect(cells(/^샤프 비율/)).toEqual(['0.61', '0.52'])
    expect(cells(/^베타/)).toEqual(['1.12'])
    expect(screen.getByText('연평균은 세금 뗀 뒤, 나머지는 날마다 가치(세금 떼기 전)로 셈')).toBeInTheDocument()
  })

  it('달러 기준이면 달러 지표로 바꾸고 모두 세금 떼기 전이라고 적는다', async () => {
    render(<ResultDetail result={result} currency="USD" timeWeighted />)
    await open()

    expect(cells(/^연평균/)).toEqual(['+9.42%', '+8.10%'])
    expect(cells(/^베타/)).toEqual(['1.20'])
    expect(screen.getByText('연평균은 모두 판 뒤, 나머지는 날마다 가치로 셈(세금 떼기 전) · 입금을 뺀 시간가중 수익률')).toBeInTheDocument()
  })

  it('양도세를 꺼도 원화 연평균은 맨 위 카드와 같은 모두 판 뒤 값이다', async () => {
    render(<ResultDetail result={{ ...result, sellToday: { ...sellToday, capitalGainsTax: null } }} currency="KRW" />)
    await open()

    expect(cells(/^연평균/)).toEqual(['+11.07%', '+8.60%'])
    expect(screen.getByText('연평균은 모두 판 뒤, 나머지는 날마다 가치로 셈(세금 떼기 전)')).toBeInTheDocument()
  })

  it('지표 옆 설명을 누르면 뜻과 이 결과의 값 풀이가 뜬다', async () => {
    render(<ResultDetail result={result} currency="KRW" />)
    await open()
    await userEvent.click(screen.getByRole('button', { name: '최대 낙폭 설명' }))

    expect(screen.getByRole('tooltip')).toHaveTextContent('-28.10%: 가장 나쁠 때 28.10% 떨어졌음')
  })

  it('지수가 없으면 내 결과 열만, 1년 미만이라 관계 지표가 없으면 지수와의 관계 칸을 두지 않는다', async () => {
    const { rerender } = render(<ResultDetail result={{ ...result, sellToday: { ...sellToday, index: null } }} currency="KRW" />)
    await open()
    expect(screen.queryByRole('columnheader', { name: 'S&P 500' })).toBeNull()
    expect(cells(/^샤프 비율/)).toEqual(['0.61'])
    expect(screen.queryByText('지수와의 관계')).toBeNull()

    const short = { ...sellToday, index: { ...sellToday.index!, relativeKrw: null } }
    rerender(<ResultDetail result={{ ...result, sellToday: short }} currency="KRW" />)
    expect(screen.getByRole('columnheader', { name: 'S&P 500' })).toBeInTheDocument()
    expect(screen.queryByText('지수와의 관계')).toBeNull()
  })

  it('연도별 양도세에 셈법과 낼 돈이 모자랄 때를 적고, 양도세를 끄면 칸이 없다', async () => {
    const { rerender } = render(<ResultDetail result={result} currency="KRW" />)
    await open()
    expect(cells(/2024년/)).toEqual(['+₩6,327,272', '₩2,500,000', '₩842,000', '기간 뒤', '₩0'])
    expect(screen.getByText(/250만원까지 공제하고 22%/)).toHaveTextContent('(모자라면 현금이 생길 때)')

    rerender(<ResultDetail result={result} currency="KRW" sellsForTax />)
    expect(screen.getByText(/250만원까지 공제하고 22%/)).toHaveTextContent('(모자라면 정한 대로 주식을 팔거나 현금이 생길 때)')

    rerender(<ResultDetail result={{ ...result, sellToday: { ...sellToday, capitalGainsTax: null } }} currency="KRW" />)
    expect(screen.queryByText('연도별 양도세')).toBeNull()
    expect(screen.getByText('양도세(계산 끔)')).toBeInTheDocument()
  })

  it('산 것이 없으면 수익 분해 없이 위험 칸을 비워 둔다', async () => {
    render(<ResultDetail result={{ sellToday: null, metricsKrw: null, metricsUsd: null }} currency="KRW" />)
    await open()

    expect(screen.queryByText('수익 분해')).toBeNull()
    expect(cells(/^연평균/)).toEqual(['-'])
  })
})
