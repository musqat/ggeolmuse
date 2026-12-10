import { useEffect, useState, type ReactNode } from 'react';
import {
  backtestAdminApi,
  chatAdminApi,
  tradeAdminApi,
  type BacktestStats,
  type ChatStats,
  type TradeStats,
} from '@services/adminApi';
import StatsRankCard, { type RankRow } from '@components/admin/StatsRankCard';
import { MODE_LABELS } from '@components/chat/recommendSettings';
import { formatNumber } from '../../utils/format';

const PERIODS = [7, 30, 90] as const;
const TABS = ['백테스트', 'AI 대화', '거래'] as const;
type Tab = (typeof TABS)[number];

// 서비스마다 받은 값 · 못 받음 · 받는 중
type Loaded<T> = { data: T } | { failed: true } | null;

const modeLabel = (mode: string) => (MODE_LABELS as Record<string, string>)[mode] ?? mode;
const plain = (rows: { key: string; count: number }[]): RankRow[] => rows.map((r) => ({ ...r, label: r.key }));

function settle<T>(promise: Promise<T>, set: (value: Loaded<T>) => void, alive: () => boolean) {
  promise.then((data) => alive() && set({ data })).catch(() => alive() && set({ failed: true }));
}

const valueOf = <T,>(loaded: Loaded<T>, pick: (data: T) => number) =>
  loaded && 'data' in loaded ? formatNumber(pick(loaded.data)) : '-';

// 관리자 통계 탭(위 요약 숫자는 늘 보이고, 아래 영역 탭마다 순위 셋)
export default function AdminStats() {
  const [days, setDays] = useState<number>(90);
  const [tab, setTab] = useState<Tab>('백테스트');
  const [backtest, setBacktest] = useState<Loaded<BacktestStats>>(null);
  const [chat, setChat] = useState<Loaded<ChatStats>>(null);
  const [trade, setTrade] = useState<Loaded<TradeStats>>(null);

  useEffect(() => {
    let alive = true;
    const isAlive = () => alive;
    settle(backtestAdminApi.getStats(days), setBacktest, isAlive);
    settle(chatAdminApi.getStats(days), setChat, isAlive);
    settle(tradeAdminApi.getStats(days), setTrade, isAlive);
    return () => {
      alive = false;
    };
  }, [days]);

  const summary: [string, string][] = [
    ['백테스트 실행', valueOf(backtest, (d) => d.runs)],
    ['종목 대화', valueOf(chat, (d) => d.conversations)],
    ['전략 추천', valueOf(chat, (d) => d.recommendations)],
    ['없는 전략 요청', valueOf(chat, (d) => d.beyond_requests)],
    ['모의 거래', valueOf(trade, (d) => d.trades)],
  ];

  return (
    <div className="min-h-screen bg-surface/50 py-8">
      <div className="max-w-7xl mx-auto px-4 sm:px-6 lg:px-8">
        <div className="mb-6 flex flex-wrap items-end justify-between gap-4">
          <div>
            <h1 className="text-3xl font-bold text-tx-1">통계</h1>
            <p className="mt-2 text-tx-2">
              최근 {days}일 많이 쓴 종목 · 전략(한국 날짜, 사용자 정보 없음, 백테스트는 로그인 실행만)
            </p>
          </div>
          <div className="flex gap-1">
            {PERIODS.map((p) => (
              <button
                key={p}
                type="button"
                aria-pressed={days === p}
                onClick={() => setDays(p)}
                className={`px-3 py-1.5 rounded-lg text-sm border ${
                  days === p ? 'bg-brand text-brand-ink border-brand' : 'border-line text-tx-2 hover:text-tx-1'
                }`}
              >
                {p}일
              </button>
            ))}
          </div>
        </div>

        <div role="group" aria-label="요약" className="grid grid-cols-2 md:grid-cols-5 gap-3">
          {summary.map(([label, value]) => (
            <div key={label} className="bg-surface rounded-lg shadow-md px-4 py-3">
              <p className="text-xs text-tx-2">{label}</p>
              <p className="mt-1 text-2xl font-semibold text-tx-1 tabular-nums">{value}</p>
            </div>
          ))}
        </div>

        <div role="tablist" className="mt-8 flex gap-1 border-b border-line">
          {TABS.map((name) => (
            <button
              key={name}
              type="button"
              role="tab"
              aria-selected={tab === name}
              onClick={() => setTab(name)}
              className={`px-4 py-2 text-sm border-b-2 -mb-px ${
                tab === name ? 'border-danger text-tx-1 font-semibold' : 'border-transparent text-tx-2 hover:text-tx-1'
              }`}
            >
              {name}
            </button>
          ))}
        </div>

        <div role="tabpanel" className="mt-4">
          {tab === '백테스트' && (
            <Panel loaded={backtest} failText="백테스트 통계를 불러오지 못했습니다.">
              {(d) => (
                <>
                  <StatsRankCard title="많이 돌린 종목" rows={plain(d.symbols)} />
                  <StatsRankCard
                    title="많이 돌린 종류"
                    rows={d.modes.map((r) => ({ ...r, label: modeLabel(r.key) }))}
                  />
                  <StatsRankCard
                    title="종류별 많이 돌린 종목"
                    rows={d.modeSymbols.map((r) => ({
                      key: `${r.mode}:${r.symbol}`,
                      label: `${modeLabel(r.mode)} · ${r.symbol}`,
                      count: r.count,
                    }))}
                  />
                </>
              )}
            </Panel>
          )}
          {tab === 'AI 대화' && (
            <Panel loaded={chat} failText="AI 대화 통계를 불러오지 못했습니다.">
              {(d) => (
                <>
                  <StatsRankCard title="물어본 종목" rows={d.symbols} />
                  <StatsRankCard title="물어본 전략 (있는 것)" rows={d.modes} />
                  <StatsRankCard title="원하는데 없는 전략" rows={d.beyond} />
                </>
              )}
            </Panel>
          )}
          {tab === '거래' && (
            <Panel loaded={trade} failText="거래 통계를 불러오지 못했습니다.">
              {(d) => <StatsRankCard title="많이 거래한 종목" rows={plain(d.symbols)} />}
            </Panel>
          )}
        </div>
      </div>
    </div>
  );
}

// 한 영역의 순위 칸들(받는 중 · 못 받음 문구 포함)
function Panel<T>({ loaded, failText, children }: {
  loaded: Loaded<T>;
  failText: string;
  children: (data: T) => ReactNode;
}) {
  if (loaded === null) return <p className="text-sm text-tx-2">불러오는 중…</p>;
  if (!('data' in loaded)) return <p className="text-sm text-danger">{failText}</p>;
  return <div className="grid grid-cols-1 md:grid-cols-3 gap-4">{children(loaded.data)}</div>;
}
