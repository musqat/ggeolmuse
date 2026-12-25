import { describe, it, expect } from 'vitest'
import { act, renderHook } from '@testing-library/react'
import { countErrors } from '../settings/checks'
import {
  SELL_RULE_DEFAULTS,
  SIGNAL_RULE_DEFAULTS,
  savedSellRules,
  savedSignalRules,
} from '../shared/ruleValues'
import type { AmountUnitValues } from '../shared/amountUnit'
import { amountUnitOf, sellRulesFieldOf, signalRulesFieldOf } from './ruleFields'
import { useModeValues } from './useModeValues'

const SUPPORTED = ['AAPL', 'QQQ']

describe('amountUnitOf', () => {
  it('고른 단위 · 주식 수를 모드 값에 남긴다', () => {
    const defaults: AmountUnitValues = { unit: 'AMOUNT', shares: '1' }
    const { result } = renderHook(() => amountUnitOf(useModeValues(defaults, () => defaults)))

    act(() => {
      result.current.setUnit('SHARES')
      result.current.setShares('3')
    })

    expect(result.current).toMatchObject({ unit: 'SHARES', shares: '3' })
  })
})

describe('sellRulesFieldOf', () => {
  const setup = () => renderHook(() => sellRulesFieldOf(useModeValues(SELL_RULE_DEFAULTS, savedSellRules))).result

  it('비어 있으면 꺼져 있고, 트레일링 스탑이나 부분 익절을 넣으면 켜진다', () => {
    const rules = setup()
    expect(rules.current.active).toBe(false)

    act(() => rules.current.trailing.onStopChange('10'))
    expect(rules.current.active).toBe(true)

    act(() => rules.current.trailing.onStopChange(''))
    act(() => rules.current.partial.onStepsChange([{ gain: '10', sell: '50' }]))
    expect(rules.current.active).toBe(true)
  })

  it('부분 익절의 고칠 칸은 단계마다 앞 칸 오류 하나로 센다', () => {
    const rules = setup()

    act(() =>
      rules.current.partial.onStepsChange([
        { gain: '', sell: '' },
        { gain: '10', sell: '0' },
        { gain: '20', sell: '50' },
      ])
    )

    expect(rules.current.messages.flatMap((message) => message?.text ?? [])).toEqual([
      '1단계 수익률 비어 있음',
      '2단계 팔 비율 0 초과 100 이하',
    ])
    expect(countErrors(rules.current.messages)).toBe(2)
  })
})

describe('signalRulesFieldOf', () => {
  const setup = () =>
    renderHook(() => signalRulesFieldOf(useModeValues(SIGNAL_RULE_DEFAULTS, savedSignalRules), 'AAPL', SUPPORTED)).result

  it('기본은 매매 종목의 신호를 다음 거래일 시가에 체결하고, 고른 값을 요청 종목 · 요약 글에 싣는다', () => {
    const rules = setup()
    expect(rules.current.signalSymbol).toBeUndefined()
    expect(rules.current.executionText).toBe('')

    act(() => rules.current.signal.onChoiceChange('other'))
    act(() => rules.current.signal.onOtherChange('qqq'))
    act(() => rules.current.execution.onChange('SAME_DAY_CLOSE'))

    expect(rules.current.signalSymbol).toBe('QQQ')
    expect(rules.current.executionText).toBe('신호 난 날 종가에 체결')
  })
})

describe('저장한 규칙 값', () => {
  it('고를 수 없는 신호 · 체결 시점은 기본값으로 읽는다', () => {
    expect(savedSignalRules({ signal: '^DJI', signalOther: 'QQQ', executionTiming: 'OPEN' })).toEqual({
      signal: 'same', signalOther: 'QQQ', executionTiming: 'NEXT_DAY_OPEN',
    })
    expect(savedSignalRules({ signal: '^GSPC', executionTiming: 'SAME_DAY_CLOSE' })).toEqual({
      signal: '^GSPC', signalOther: '', executionTiming: 'SAME_DAY_CLOSE',
    })
  })

  it('모양이 다른 부분 익절 단계는 빼고 읽는다', () => {
    expect(savedSellRules({ trailingStop: '10', partialTakeProfits: [{ gain: '10', sell: '30' }, { gain: 5 }] })).toEqual({
      trailingStop: '10', trailingSell: '', partialTakeProfits: [{ gain: '10', sell: '30' }],
    })
  })
})
