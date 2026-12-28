import type { SellToday } from '../../../services/api';
import { hasValue } from '../../../utils/gainLoss';
import { formatPercent, formatSigned } from '../../../utils/format';

// 화면에 적는 지수 이름
export const INDEX_NAME = 'S&P 500';

export const formatPoint = (value: number) => `${value.toFixed(2)}%p`;

// 'YYYY-MM-DD' 두 날 사이(1년부터 년 · 개월, 한 달부터 개월, 그 아래는 일)
export const spanText = (start: string, end: string) => {
  const [fromYear, fromMonth, fromDay] = start.split('-').map(Number);
  const [toYear, toMonth, toDay] = end.split('-').map(Number);
  const months = (toYear - fromYear) * 12 + (toMonth - fromMonth) - (toDay < fromDay ? 1 : 0);
  if (months < 1) return `${Math.round((Date.parse(end) - Date.parse(start)) / 86_400_000)}일`;
  const years = Math.floor(months / 12);
  return [years > 0 && `${years}년`, months % 12 > 0 && `${months % 12}개월`].filter(Boolean).join(' ');
};

// 지수 대비 값과 지수 수익률 글(둘 다 1년 이상이면 연평균 차, 아니면 기간 수익률 차, 지수가 없으면 null)
export const indexGap = ({ cagr, returnPercent, index }: SellToday) => {
  if (!index) return null;
  if (hasValue(cagr) && hasValue(index.cagr)) {
    return { gap: cagr - index.cagr, yearly: true, note: `${INDEX_NAME} 연 ${formatSigned(index.cagr, formatPercent)}` };
  }
  return {
    gap: returnPercent - index.returnPercent,
    yearly: false,
    note: `${INDEX_NAME} 같은 기간 ${formatSigned(index.returnPercent, formatPercent)}`,
  };
};
