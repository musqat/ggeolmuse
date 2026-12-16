import { MA_MAX_WINDOW, MA_MIN_WINDOW } from '../shared/maWindows';

// 고른 기간 주변 후보 배율(반 · 4분의 3 · 그대로 · 1.5배 · 2배)
const SCALES = [0.5, 0.75, 1, 1.5, 2];

// 고른 기간의 배율마다 반올림해 2 ~ 250 안으로 자르고 겹침을 뺀 오름차순 후보(5개까지, 고른 기간 포함)
export const windowCandidates = (selected: number): number[] => {
  const scaled = SCALES.map((scale) => Math.min(MA_MAX_WINDOW, Math.max(MA_MIN_WINDOW, Math.round(selected * scale))));
  return [...new Set(scaled)].sort((a, b) => a - b);
};

// 수익률 크기를 가장 큰 칸 대비 세 단계 진하기로(0 · 값 없음은 색 없음)
const HEAT = {
  gain: ['bg-gain/10', 'bg-gain/25', 'bg-gain/40'],
  loss: ['bg-loss/10', 'bg-loss/25', 'bg-loss/40'],
} as const;

export const heatClass = (value: number | null, maxAbs: number): string => {
  if (value == null || value === 0 || maxAbs <= 0) return '';
  const step = Math.min(2, Math.floor((Math.abs(value) / maxAbs) * 3));
  return HEAT[value > 0 ? 'gain' : 'loss'][step];
};
