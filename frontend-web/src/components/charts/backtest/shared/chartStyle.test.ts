import { describe, it, expect } from 'vitest';
import { dateAxis, formatDayTick, formatKrwTick, formatUsdTick } from './chartStyle';

describe('formatDayTick', () => {
  it('월 · 일을 앞자리 0 없이 쓴다', () => {
    expect(formatDayTick('2026-03-01')).toBe('3/1');
    expect(formatDayTick('2026-12-31')).toBe('12/31');
  });
});

describe('dateAxis', () => {
  it('기간이 1년 이하면 날짜마다 월/일 눈금', () => {
    const axis = dateAxis(['2026-03-02', '2026-03-03']);

    expect(axis.ticks).toBeUndefined();
    expect(axis.tickFormatter('2026-03-02')).toBe('3/2');
  });

  it('기간이 1년을 넘으면 달마다 첫 날에 연.월 눈금', () => {
    const axis = dateAxis(['2023-01-03', '2023-01-31', '2023-02-01', '2024-03-04']);

    expect(axis.ticks).toEqual(['2023-01-03', '2023-02-01', '2024-03-04']);
    expect(axis.tickFormatter('2023-01-03')).toBe('23.1');
    expect(axis.tickFormatter('2024-03-04')).toBe('24.3');
  });
});

describe('formatKrwTick', () => {
  it('1억 아래는 만 단위, 1억부터는 억 단위로 줄인다', () => {
    expect(formatKrwTick(1400000)).toBe('₩140만');
    expect(formatKrwTick(100000000)).toBe('₩1억');
    expect(formatKrwTick(123000000)).toBe('₩1.2억');
  });

  it('1만 아래는 원 단위로, 만 단위로 떨어지지 않으면 소수 한 자리까지 적는다', () => {
    expect(formatKrwTick(2500)).toBe('₩2,500');
    expect(formatKrwTick(305000)).toBe('₩30.5만');
    expect(formatKrwTick(310000)).toBe('₩31만');
  });

  it('0 은 단위 없이, 음수는 부호를 통화 기호 앞에 둔다', () => {
    expect(formatKrwTick(0)).toBe('₩0');
    expect(formatKrwTick(-250000)).toBe('-₩25만');
    expect(formatKrwTick(-123000000)).toBe('-₩1.2억');
  });
});

describe('formatUsdTick', () => {
  it('달러 단위로 반올림하고 천 단위 쉼표를 넣는다', () => {
    expect(formatUsdTick(1499.6)).toBe('$1,500');
    expect(formatUsdTick(0)).toBe('$0');
  });

  it('딱 떨어지지 않는 1,000달러 아래 눈금은 소수까지 쓴다', () => {
    expect(formatUsdTick(2.6)).toBe('$2.60');
    expect(formatUsdTick(0.035)).toBe('$0.035');
    expect(formatUsdTick(300)).toBe('$300');
  });

  it('음수는 부호를 통화 기호 앞에 둔다', () => {
    expect(formatUsdTick(-20)).toBe('-$20');
  });
});
