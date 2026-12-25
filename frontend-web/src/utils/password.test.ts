import { describe, it, expect } from 'vitest'
import { isValidPassword } from './password'

describe('비밀번호 규칙', () => {
  it.each(['abcd123!', 'abcd123#', 'Abc-1234', 'a1!' + 'x'.repeat(69), 'a1!' + '가'.repeat(23)])('영문 · 숫자 · 특수문자가 있고 8 ~ 72자면 맞다: %s', (password) => {
    expect(isValidPassword(password)).toBe(true)
  })

  it.each([
    ['짧음', 'ab1!'],
    ['숫자 없음', 'abcdefg!'],
    ['영문 없음', '1234567!'],
    ['특수문자 없음', 'abcd1234'],
    ['73자', 'a1!' + 'x'.repeat(70)],
    ['한글이 섞여 72바이트를 넘음', 'a1!' + '가'.repeat(24)],
  ])('%s이면 안 맞다', (_, password) => {
    expect(isValidPassword(password)).toBe(false)
  })
})
