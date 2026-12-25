// 기록의 요청 칸 값 → 화면 칸 글

export type Fields = Record<string, unknown>;

export const text = (value: unknown): string => (typeof value === 'number' || typeof value === 'string' ? String(value) : '');

export const num = (value: unknown): number | undefined =>
  typeof value === 'number' && Number.isFinite(value) ? value : undefined;

// 소수 비율 → 퍼센트 글(나눗셈 끝자리 오차를 버림, 없으면 빈 칸)
export const percent = (rate: unknown): string => {
  const value = num(rate);
  return value === undefined ? '' : String(Number((value * 100).toFixed(6)));
};
