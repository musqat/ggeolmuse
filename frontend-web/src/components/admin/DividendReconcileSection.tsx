import { useEffect, useRef, useState } from 'react';
import { tradeAdminApi, type PayoutDiff } from '@services/adminApi';
import { useAdminAction } from '@/hooks/useAdminAction';
import { Spinner } from '@/components/common/Spinner';
import { SOLID_BUTTON } from '@/styles/buttons';
import { getServerMessage } from '@/utils/apiError';
import { formatNumber } from '../../utils/format';

// 재계산 뒤 차이를 다시 조회하는 간격 · 기다리는 최대 시간
const POLL_MS = 2_000;
const WAIT_MS = 30_000;

const sleep = (ms: number) => new Promise((resolve) => setTimeout(resolve, ms));
const amount = (value: number) => formatNumber(value, { maximumFractionDigits: 4 });
const HEAD = 'px-4 py-2 text-right text-xs font-medium text-tx-2';
const CELL = 'px-4 py-2 text-right text-sm text-tx-1';

interface Props {
  pollMs?: number;
  waitMs?: number;
}

// 배당 몫 전체 재계산 칸(지금 다른 계좌 · 재계산 뒤 맞춰질 때까지 기다린 결과)
export default function DividendReconcileSection({ pollMs = POLL_MS, waitMs = WAIT_MS }: Props) {
  const [diffs, setDiffs] = useState<PayoutDiff[] | null>(null);
  const [requested, setRequested] = useState<number | null>(null);
  const [waiting, setWaiting] = useState(false);
  const { loading, error, setError, run } = useAdminAction();
  // 화면을 떠나면 다시 조회를 멈춤
  const alive = useRef(true);

  useEffect(() => {
    alive.current = true;
    tradeAdminApi
      .getPayoutDiff()
      .then((latest) => alive.current && setDiffs(latest))
      .catch(() => alive.current && setError('배당 몫 차이를 불러오지 못했습니다.'));
    return () => {
      alive.current = false;
    };
  }, [setError]);

  // 차이가 없어지거나 기다리는 시간이 지날 때까지 다시 조회
  const waitUntilSettled = async () => {
    const deadline = Date.now() + waitMs;
    for (;;) {
      await sleep(pollMs);
      if (!alive.current) return;
      const latest = await tradeAdminApi.getPayoutDiff();
      if (!alive.current) return;
      setDiffs(latest);
      if (latest.length === 0 || Date.now() >= deadline) return;
    }
  };

  const reconcile = () =>
    run({
      confirm: { text: '체결이 있는 모든 계좌 · 종목의 배당 몫을 다시 계산해 보냅니다. 계속할까요?' },
      call: async () => {
        setRequested((await tradeAdminApi.reconcileDividends()).requested);
        setWaiting(true);
        try {
          await waitUntilSettled();
        } finally {
          if (alive.current) setWaiting(false);
        }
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
      <Summary diffs={diffs} requested={requested} waiting={waiting} />
      {!waiting && diffs && diffs.length > 0 && <DiffTable diffs={diffs} />}
      {error && <p className="mt-3 text-sm text-danger">{error}</p>}
    </div>
  );
}

// 지금 상태 한 줄(기다리는 중 · 재계산 끝 · 다른 계좌 수)
function Summary({ diffs, requested, waiting }: { diffs: PayoutDiff[] | null; requested: number | null; waiting: boolean }) {
  if (waiting) {
    return (
      <div className="mt-3 flex items-center gap-2 text-sm text-tx-1">
        <Spinner size="sm" />
        <span>재계산 요청 {formatNumber(requested ?? 0)}곳 · 맞춰지기를 기다리는 중</span>
      </div>
    );
  }
  if (diffs === null) return null;
  const done = requested !== null;
  const text =
    diffs.length === 0
      ? done
        ? `재계산 끝 · ${formatNumber(requested)}곳을 다시 계산해 배당 몫이 모두 맞습니다`
        : '배당 몫이 모두 맞습니다'
      : done
        ? `재계산 요청 ${formatNumber(requested)}곳 · 아직 배당 몫이 다른 계좌 ${formatNumber(diffs.length)}곳`
        : `배당 몫이 다른 계좌 ${formatNumber(diffs.length)}곳`;
  return <p className="mt-3 text-sm text-tx-1">{text}</p>;
}

// 다른 계좌마다 넣은 배당 · 받을 몫 · 차이
function DiffTable({ diffs }: { diffs: PayoutDiff[] }) {
  return (
    <div className="mt-3 overflow-x-auto">
      <table className="w-full">
        <thead className="bg-surface/50">
          <tr>
            <th className={HEAD}>계좌</th>
            <th className={HEAD}>다른 배당락일</th>
            <th className={HEAD}>넣은 배당</th>
            <th className={HEAD}>받을 몫</th>
            <th className={HEAD}>차이</th>
          </tr>
        </thead>
        <tbody>
          {diffs.map((d) => (
            <tr key={d.accountId} className="border-t border-line">
              <td className={CELL}>{d.accountId}</td>
              <td className={CELL}>{formatNumber(d.differingRows)}</td>
              <td className={CELL}>{amount(d.settled)}</td>
              <td className={CELL}>{amount(d.target)}</td>
              <td className={CELL}>{amount(d.delta)}</td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}
