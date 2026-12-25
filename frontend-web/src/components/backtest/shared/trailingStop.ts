import type { TrailingStopRequest } from '@services/api';
import { toRate } from './maBand';

// 트레일링 스탑 칸(고점 대비 하락 % · 보유의 팔 %)을 요청 비율로, 하락을 비우면 끔 · 팔 비율을 비우면 전량(요청 비율로 바꾼 값이 범위 밖이면 null)
export const toTrailingStop = (stop: string, sell: string): TrailingStopRequest | null => {
  const stopText = stop.trim();
  const sellText = sell.trim();
  if (!stopText) return sellText ? null : {};
  const trailingStopRate = toRate(Number(stopText));
  if (!(trailingStopRate > 0 && trailingStopRate < 1)) return null;
  if (!sellText) return { trailingStopRate };
  const trailingSellRate = toRate(Number(sellText));
  if (!(trailingSellRate > 0 && trailingSellRate <= 1)) return null;
  return { trailingStopRate, trailingSellRate };
};

// 트레일링 스탑을 켰는지(배당 재투자와 함께 못 씀)
export const hasTrailingStop = (stop?: string): boolean => Boolean(stop?.trim());
