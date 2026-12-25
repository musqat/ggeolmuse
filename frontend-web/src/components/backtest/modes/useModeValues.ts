import { useState } from 'react';

export interface ModeValues<T> {
  values: T;
  // 칸 하나를 바꾸는 함수
  on: <K extends keyof T>(key: K) => (value: T[K]) => void;
  // 바로 전 값에서 여러 칸을 한 번에 바꿈
  update: (next: (prev: T) => Partial<T>) => void;
  // 저장한 값으로 바꿈
  load: (saved: unknown) => void;
}

// 모드 하나의 칸 값과 바꾸는 함수
export const useModeValues = <T extends object>(defaults: T, readSaved: (saved: unknown) => T): ModeValues<T> => {
  const [values, setValues] = useState(defaults);
  return {
    values,
    on: (key) => (value) => setValues((prev) => ({ ...prev, [key]: value })),
    update: (next) => setValues((prev) => ({ ...prev, ...next(prev) })),
    load: (saved) => setValues(readSaved(saved)),
  };
};
