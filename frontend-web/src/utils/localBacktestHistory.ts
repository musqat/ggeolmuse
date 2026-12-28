import type { BacktestHistoryDto } from '../services/api';

const STORAGE_KEY = 'ggeolmuse_backtest_history';
const MAX_ENTRIES = 50;

export type LocalBacktestEntry = Omit<BacktestHistoryDto, 'userId'> & { userId: 'local' };

// 실행한 요청과 결과 숫자를 이 기기에 남김(최근 50건)
export function saveLocalBacktestHistory(
  backtestType: BacktestHistoryDto['backtestType'],
  requestParams: object,
  fxRateMode: 'auto' | 'manual',
  backtestMode?: BacktestHistoryDto['backtestMode'],
  summary?: Pick<BacktestHistoryDto, 'totalReturnPercent' | 'finalAssetKrw' | 'cagr' | 'mdd'>
): void {
  try {
    const existing = getLocalBacktestHistory();
    const entry: LocalBacktestEntry = {
      backtestId: `local_${Date.now()}_${Math.random().toString(36).slice(2, 7)}`,
      userId: 'local',
      backtestType,
      backtestMode,
      requestParams: JSON.stringify(requestParams),
      fxRateMode,
      createdAt: new Date().toISOString(),
      ...summary,
    };
    const updated = [entry, ...existing].slice(0, MAX_ENTRIES);
    localStorage.setItem(STORAGE_KEY, JSON.stringify(updated));
  } catch {
    // localStorage 쓰기 실패 무시
  }
}

export function getLocalBacktestHistory(): LocalBacktestEntry[] {
  try {
    const raw = localStorage.getItem(STORAGE_KEY);
    if (!raw) return [];
    return JSON.parse(raw) as LocalBacktestEntry[];
  } catch {
    // 저장된 값이 깨졌으면 빈 목록부터
    return [];
  }
}
