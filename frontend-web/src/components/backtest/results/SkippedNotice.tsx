import React from 'react';
import type { SkippedItem } from '../../../services/api';

// 오류 코드마다 비교에서 빠진 이유(없는 코드는 서버 문구)
const REASONS: Record<string, string> = {
  STOCK_DATA_NOT_FOUND: '고른 기간에 시세가 없음(시작일 뒤에 상장했거나 거래가 멈춤)',
  SIGNAL_DATA_NOT_FOUND: '신호 종목의 시세가 없음',
  INSUFFICIENT_INVESTMENT: '금액이 모자라 한 주도 살 수 없음',
};

const reasonOf = ({ code, message }: SkippedItem) => (code && REASONS[code]) || message || '계산 중 오류가 남';

interface SkippedNoticeProps {
  label: string;
  items?: SkippedItem[] | null;
  // 화면에 적는 이름(전략 코드 → 이름)
  nameOf?: (name: string) => string;
}

// 계산하지 못해 비교에서 빠진 종목 · 전략과 이유가 있을 때의 알림
export const SkippedNotice: React.FC<SkippedNoticeProps> = ({ label, items, nameOf = (name) => name }) => {
  if (!items || items.length === 0) return null;
  return (
    <div role="note" className="text-sm text-warning bg-warning-soft/10 border border-warning-soft/40 rounded-lg px-3 py-2">
      <p>계산하지 못해 비교에서 뺀 {label}</p>
      <ul className="mt-1 list-inside list-disc">
        {items.map((item) => (
          <li key={item.name}>
            {nameOf(item.name)}: {reasonOf(item)}
          </li>
        ))}
      </ul>
    </div>
  );
};
