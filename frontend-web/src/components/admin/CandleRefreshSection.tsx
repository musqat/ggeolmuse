import { useEffect, useRef, useState } from 'react';
import { RefreshCw } from 'lucide-react';
import { marketAdminApi, type UnadjustedResponse, type RefreshAllResponse } from '@services/adminApi';
import { notify } from '@/components/common/notify';
import { getApiErrorMessage } from '../../utils/apiError';
import { formatNumber } from '../../utils/format';

// 한 번에 보내는 종목 수(요청 본문이 너무 커지지 않게 나눔)
const CHUNK = 200;
// 탐색 결과 폴링 간격(탐색이 몇 분 걸림)
const POLL_MS = 5000;
// 다시 받기 시작일(분할은 과거 가격 전체를 바꿈)
const FULL_FROM = '1970-01-01';

// 오늘에서 몇 달 전 날짜(yyyy-MM-dd)
const monthsAgo = (months: number) => {
  const d = new Date();
  d.setMonth(d.getMonth() - months);
  const pad = (n: number) => String(n).padStart(2, '0');
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}`;
};

// 탐색 종류별 제목 · 설명 · 탐색 API · 시작일 기본값(분할은 매달 점검, 빈 구간은 최근 2년)
const KINDS = {
  split: {
    title: '분할 미반영 종목 정비',
    description: '시작일 이후 분할이 났는데 그 뒤로 1970년부터 다시 받지 않은 종목을 찾습니다. 전체 다시 받기는 활성 종목 전부를 받고 하루쯤 걸립니다.',
    find: marketAdminApi.findUnadjustedSymbols,
    start: marketAdminApi.startUnadjustedScan,
    defaultFrom: () => monthsAgo(1),
    refreshAll: true,
  },
  gap: {
    title: '일봉 빈 구간 종목 정비',
    description: '시작일 이후 두 일봉 사이가 20일 넘게 빈 활성 종목을 찾습니다. 다시 받기는 찾은 종목만 1970년부터 받습니다.',
    find: marketAdminApi.findCandleGaps,
    start: marketAdminApi.startCandleGapScan,
    defaultFrom: () => monthsAgo(24),
    refreshAll: false,
  },
} as const;

export default function CandleRefreshSection({ kind = 'split' }: { kind?: keyof typeof KINDS }) {
  const config = KINDS[kind];
  const [from, setFrom] = useState(config.defaultFrom);
  const [scan, setScan] = useState<UnadjustedResponse | null>(null);
  const [lastAll, setLastAll] = useState<RefreshAllResponse | null>(null);
  const [loading, setLoading] = useState(false);
  const [progress, setProgress] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);
  const timer = useRef<number | null>(null);

  const stopPolling = () => {
    if (timer.current !== null) {
      window.clearInterval(timer.current);
      timer.current = null;
    }
  };

  // 들어오면 마지막 결과부터 받고 도는 중이면 폴링을 이어 감
  useEffect(() => {
    let alive = true;
    config
      .find()
      .then((res) => {
        if (!alive) return;
        setScan(res);
        if (res.running) startPolling();
      })
      .catch(() => undefined);
    if (config.refreshAll) {
      marketAdminApi
        .findLastRefreshAll()
        .then((res) => {
          if (alive) setLastAll(res);
        })
        .catch(() => undefined);
    }
    return () => {
      alive = false;
      stopPolling();
    };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  const startPolling = () => {
    stopPolling();
    timer.current = window.setInterval(async () => {
      try {
        const res = await config.find();
        setScan(res);
        if (!res.running) {
          stopPolling();
          if (res.error) setError(`탐색 실패: ${res.error}`);
        }
      } catch {
        stopPolling();
        setError('탐색 결과를 받지 못했습니다.');
      }
    }, POLL_MS);
  };

  const startScan = async () => {
    setError(null);
    setProgress(null);
    try {
      const res = await config.start(from);
      setScan(res);
      startPolling();
    } catch (err) {
      setError('탐색을 시작하지 못했습니다.');
      console.error('start scan failed:', err);
    }
  };

  const refresh = async () => {
    const symbols = scan?.symbols ?? [];
    if (symbols.length === 0) return;
    if (!(await notify.confirm(`${symbols.length}개 종목을 ${FULL_FROM} 부터 다시 받습니다. 계속할까요?`))) return;

    setLoading(true);
    setError(null);
    let published = 0;
    try {
      for (let i = 0; i < symbols.length; i += CHUNK) {
        const chunk = symbols.slice(i, i + CHUNK);
        const res = await marketAdminApi.refreshCandles(chunk, FULL_FROM);
        published += res.published;
        setProgress(`${Math.min(i + CHUNK, symbols.length)} / ${symbols.length} 발행 완료`);
      }
      setProgress(`${published}개 발행 완료. 수집은 백그라운드에서 이어집니다. 수집이 끝난 뒤 찾기를 다시 누르면 받은 종목이 빠집니다`);
    } catch (err) {
      setError('재수집 요청에 실패했습니다.');
      console.error('refresh candles failed:', err);
    } finally {
      setLoading(false);
    }
  };

  const refreshAll = async () => {
    if (!(await notify.confirm(`활성 종목 전체를 ${FULL_FROM} 부터 다시 받습니다. 1분에 20종목씩 받아 하루쯤 걸립니다. 계속할까요?`))) return;

    setLoading(true);
    setError(null);
    setProgress(null);
    try {
      const res = await marketAdminApi.refreshAllCandles();
      setLastAll(res);
      setProgress(`${formatNumber(res.published)}개를 1분에 20종목씩 받기 시작했습니다. 백그라운드에서 하루쯤 이어집니다`);
    } catch (err) {
      setError(getApiErrorMessage(err, '전체 재수집 요청에 실패했습니다.'));
      console.error('refresh all candles failed:', err);
    } finally {
      setLoading(false);
    }
  };

  const running = scan?.running ?? false;
  const symbols = scan?.symbols ?? [];

  return (
    <div className="bg-surface rounded-lg shadow-md p-4 mb-6">
      <div className="mb-3">
        <h2 className="text-lg font-semibold text-tx-1">{config.title}</h2>
        <p className="mt-1 text-sm text-tx-2">{config.description}</p>
      </div>

      <div className="flex flex-wrap items-end gap-2">
        <label className="flex flex-col gap-1">
          <span className="text-xs text-tx-3">시작일</span>
          <input
            type="date"
            value={from}
            onChange={(e) => setFrom(e.target.value)}
            className="px-3 py-2 border border-line-strong rounded-lg focus:outline-none focus:ring-2 focus:ring-brand"
          />
        </label>

        <button
          onClick={startScan}
          disabled={running || loading}
          className="px-5 py-2 bg-brand text-brand-ink rounded-lg hover:bg-brand-dark disabled:opacity-50 flex items-center gap-1.5"
        >
          {running && <RefreshCw className="w-4 h-4 animate-spin" />}
          {running ? '탐색 중' : '찾기'}
        </button>

        <button
          onClick={refresh}
          disabled={loading || running || symbols.length === 0}
          className="px-5 py-2 border border-line-strong rounded-lg hover:bg-hover disabled:opacity-50 flex items-center gap-1.5"
        >
          <RefreshCw className={`w-4 h-4 ${loading ? 'animate-spin' : ''}`} />
          {symbols.length > 0 ? `${symbols.length}개 다시 받기` : '다시 받기'}
        </button>

        {config.refreshAll && (
          <button
            onClick={refreshAll}
            disabled={loading || running}
            className="px-5 py-2 border border-line-strong rounded-lg hover:bg-hover disabled:opacity-50"
          >
            전체 다시 받기
          </button>
        )}
      </div>

      {config.refreshAll && (
        <p className="mt-2 text-xs text-tx-3">
          마지막 전체 다시 받기{' '}
          {lastAll?.lastRunAt
            ? `${lastAll.lastRunAt.replace('T', ' ').slice(0, 16)} · ${formatNumber(lastAll.published)}개 발행`
            : '기록 없음'}
        </p>
      )}

      {error && <p className="mt-3 text-sm text-danger">{error}</p>}
      {progress && <p className="mt-3 text-sm text-tx-2">{progress}</p>}

      {running && (
        <p className="mt-3 text-sm text-tx-2">탐색이 도는 중입니다. 몇 분 걸립니다.</p>
      )}

      {!running && scan?.finishedAt && (
        <div className="mt-3">
          <p className="text-sm text-tx-2">
            지난 찾기 · {scan.from} 이후 {scan.error ? '실패' : `${scan.count}개`}
            <span className="text-tx-3 ml-2">
              {new Date(scan.finishedAt).toLocaleString('ko-KR')} · {Math.round(scan.tookMillis / 1000)}초
            </span>
          </p>
          {symbols.length > 0 && (
            <div className="mt-2 max-h-40 overflow-y-auto text-xs text-tx-3 font-mono leading-5">
              {symbols.join(', ')}
            </div>
          )}
        </div>
      )}
    </div>
  );
}
