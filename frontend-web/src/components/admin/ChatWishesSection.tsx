import { useEffect, useState } from 'react';
import { chatAdminApi, type ChatWish } from '@services/adminApi';
import { formatNumber } from '../../utils/format';

const HEAD = 'px-4 py-2 text-left text-xs font-medium text-tx-2';
const CELL = 'px-4 py-2 text-sm text-tx-1';

// 사용자가 AI 백테스트 추천으로 원한 전략(많이 원한 순)
export default function ChatWishesSection() {
  const [wishes, setWishes] = useState<ChatWish[] | null>(null);
  const [days, setDays] = useState(90);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    let alive = true;
    chatAdminApi
      .getWishes()
      .then((res) => {
        if (!alive) return;
        setWishes(res.wishes);
        setDays(res.days);
      })
      .catch(() => alive && setError('원한 전략을 불러오지 못했습니다.'));
    return () => {
      alive = false;
    };
  }, []);

  return (
    <div className="bg-surface rounded-lg shadow-md p-4 mt-6">
      <h2 className="text-lg font-semibold text-tx-1">원한 전략</h2>
      <p className="mt-1 text-sm text-tx-2">
        최근 {days}일 AI 백테스트 추천 요청의 전략 모양(종목 · 금액 · 날짜 · 사용자 정보 없음)
      </p>
      {error && <p className="mt-3 text-sm text-danger">{error}</p>}
      {wishes && wishes.length === 0 && <p className="mt-3 text-sm text-tx-2">최근 {days}일 추천 요청이 없습니다</p>}
      {wishes && wishes.length > 0 && (
        <div className="mt-3 overflow-x-auto">
          <table className="w-full">
            <thead className="bg-surface/50">
              <tr>
                <th className={HEAD}>순위</th>
                <th className={HEAD}>전략</th>
                <th className={`${HEAD} text-right`}>요청</th>
              </tr>
            </thead>
            <tbody>
              {wishes.map((wish, i) => (
                <tr key={wish.summary} className="border-t border-line">
                  <td className={CELL}>{i + 1}</td>
                  <td className={CELL}>{wish.summary}</td>
                  <td className={`${CELL} text-right`}>{formatNumber(wish.count)}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
    </div>
  );
}
