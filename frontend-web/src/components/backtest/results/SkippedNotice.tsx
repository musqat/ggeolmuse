import React from 'react';

// 계산하지 못해 비교에서 빠진 종목 · 전략이 있을 때의 알림
export const SkippedNotice: React.FC<{ label: string; names?: string[] | null }> = ({ label, names }) => {
  if (!names || names.length === 0) return null;
  return (
    <p role="note" className="text-sm text-warning bg-warning-soft/10 border border-warning-soft/40 rounded-lg px-3 py-2">
      계산하지 못해 비교에서 뺀 {label}: {names.join(' · ')}
    </p>
  );
};
