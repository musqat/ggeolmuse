import { useState } from 'react';
import { tradeAdminApi } from '@services/adminApi';
import { useAdminAction } from '@/hooks/useAdminAction';
import { SOLID_BUTTON } from '@/styles/buttons';
import { getServerMessage } from '@/utils/apiError';
import { formatNumber } from '../../utils/format';

// 배당 몫 전체 재계산 칸
export default function DividendReconcileSection() {
  const [requested, setRequested] = useState<number | null>(null);
  const { loading, error, run } = useAdminAction();

  const reconcile = () =>
    run({
      confirm: { text: '체결이 있는 모든 계좌 · 종목의 배당 몫을 다시 계산해 보냅니다. 계속할까요?' },
      call: async () => {
        setRequested((await tradeAdminApi.reconcileDividends()).requested);
      },
      failure: (err) => getServerMessage(err) ?? '배당 몫 재계산을 요청하지 못했습니다.',
    });

  return (
    <div className="bg-surface rounded-lg shadow-md p-4 mb-6">
      <div className="mb-3">
        <h2 className="text-lg font-semibold text-tx-1">배당 몫</h2>
        <p className="mt-1 text-sm text-tx-2">
          서비스 사이 호출이 막혀 배당 몫이 빠졌을 때 씁니다. 계좌 · 종목마다 체결 기록으로 다시 계산해 바뀐 몫만 반영합니다.
        </p>
      </div>
      <button
        onClick={() => void reconcile()}
        disabled={loading}
        className={`px-5 py-2 ${SOLID_BUTTON.info} rounded-lg disabled:opacity-50`}
      >
        배당 몫 전체 재계산
      </button>
      {requested !== null && <p className="mt-3 text-sm text-tx-1">재계산 요청 {formatNumber(requested)}곳</p>}
      {error && <p className="mt-3 text-sm text-danger">{error}</p>}
    </div>
  );
}
