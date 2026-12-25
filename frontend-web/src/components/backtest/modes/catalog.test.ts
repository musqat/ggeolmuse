import { describe, it, expect } from 'vitest'
import { MODES, historyModeLabel, modeOfHistory } from './catalog'
import { MODE_IDS } from '../settings/modeGroups'

describe('모드 표', () => {
  it('모드 고르기의 모드마다 이름과 기록 모드가 있고 기록 모드로 되찾는다', () => {
    expect(Object.keys(MODES).sort()).toEqual([...MODE_IDS].sort())
    for (const mode of MODE_IDS) expect(modeOfHistory(MODES[mode].historyMode)).toBe(mode)
  })

  it('모르는 기록 모드는 그대로 보인다', () => {
    expect(historyModeLabel('CONDITIONAL_PURCHASE')).toBe('조건부')
    expect(historyModeLabel('SENSITIVITY')).toBe('SENSITIVITY')
    expect(modeOfHistory(null)).toBeUndefined()
  })
})
