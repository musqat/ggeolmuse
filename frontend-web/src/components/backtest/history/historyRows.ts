import type { BacktestHistoryDto } from '../../../services/api';
import { NO_VALUE } from '../../../utils/format';

// 기록 목록 정렬 기준(최근 · 수익률 높은 순 · 낙폭 얕은 순)
export type HistorySort = 'recent' | 'return' | 'mdd';

// 서버 기록 번호, 없으면 이 기기 기록 번호
export const historyKey = (history: BacktestHistoryDto) => String(history.id ?? history.backtestId);

// 기준대로 정렬한 새 목록(값이 없는 기록은 끝, 같으면 최근 것 먼저)
export const sortHistory = (rows: BacktestHistoryDto[], by: HistorySort): BacktestHistoryDto[] => {
  const recent = (a: BacktestHistoryDto, b: BacktestHistoryDto) => b.createdAt.localeCompare(a.createdAt);
  if (by === 'recent') return [...rows].sort(recent);
  const value = (row: BacktestHistoryDto) => (by === 'return' ? row.totalReturnPercent : row.mdd);
  const byValue = (a: BacktestHistoryDto, b: BacktestHistoryDto) => {
    const x = value(a);
    const y = value(b);
    if(x == null && y == null) return recent(a,b);
    if(x == null) return 1;
    if(y == null) return -1;
    return y - x || recent(a,b);
  }

  return [...rows].sort(byValue);
};

// 설정 한 칸의 두 값
export type SettingDiff = { key: string; left: string; right: string };

const show = (value: unknown) =>
  value === undefined || value === null ? NO_VALUE : typeof value === 'object' ? JSON.stringify(value) : String(value);

const parse = (json: string): Record<string, unknown> => {
  try {
    const value: unknown = JSON.parse(json);
    return typeof value === 'object' && value !== null && !Array.isArray(value) ? (value as Record<string, unknown>) : {};
  } catch {
    return {};
  }
};

// 두 요청 JSON 에서 값이 다른 칸(왼쪽에 먼저 나온 차례, 그다음 오른쪽에만 있는 칸, 주인 칸은 뺌)
export const settingDiff = (leftJson: string, rightJson: string): SettingDiff[] => {
  const left = parse(leftJson);
  const right = parse(rightJson);
  const keys = [...new Set([...Object.keys(left), ...Object.keys(right)])];
  return keys
    .filter((key) => key !== 'userId' && JSON.stringify(left[key]) !== JSON.stringify(right[key]))
    .map((key) => ({ key, left: show(left[key]), right: show(right[key]) }));
};
