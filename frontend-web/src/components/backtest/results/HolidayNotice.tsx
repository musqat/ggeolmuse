import React from 'react';

interface HolidayNoticeProps {
  label: string;
  chosen?: string | null;
  traded?: string | null;
  // 비교에서 일부 종목만 다른 날 샀을 때의 그 종목
  symbols?: string[];
}

// 고른 날에 시세가 없어 다른 거래일 종가로 산 경우의 알림
export const HolidayNotice: React.FC<HolidayNoticeProps> = ({ label, chosen, traded, symbols }) => {
  if (!chosen || !traded || chosen === traded) return null;
  const day = `${traded > chosen ? '다음' : '그 전'} 거래일(${traded}) 종가로 샀습니다.`;
  return (
    <p className="text-sm text-warning bg-warning-soft/10 border border-warning-soft/40 rounded-lg px-3 py-2">
      {symbols
        ? `${symbols.join(' · ')}: 선택한 ${label}(${chosen})에 시세가 없어 ${day}`
        : `선택한 ${label}(${chosen})은 휴장일이라 ${day}`}
    </p>
  );
};
