import type { TradeResult } from '../services/api';

interface FollowOptions {
  // 최대 조회 횟수 · 회차 사이 기다림
  tries?: number;
  intervalMs?: number;
  wait?: (ms: number) => Promise<void>;
}

const sleep = (ms: number) => new Promise<void>((resolve) => setTimeout(resolve, ms));

// 정산 대기 체결을 회차마다 기다렸다 다시 물어 대기가 끝난 체결을(끝까지 대기면 마지막에 본 것, 한 번도 못 받으면 null)
export const followPendingTrade = async (
  fetchTrade: () => Promise<TradeResult>,
  { tries = 6, intervalMs = 1000, wait = sleep }: FollowOptions = {},
): Promise<TradeResult | null> => {
  let last: TradeResult | null = null;
  for (let round = 0; round < tries; round++) {
    await wait(intervalMs);
    try {
      last = await fetchTrade();
    } catch {
      continue;
    }
    if (last.status !== 'PENDING') return last;
  }
  return last;
};
