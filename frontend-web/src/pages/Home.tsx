import React, { useMemo } from 'react';
import { Link } from 'react-router-dom';
import { useQuery } from '@tanstack/react-query';
import { stockApi } from '../services/api';
import type { OHLCData } from '../types/ohlc';
import { getTodayString, parseLocalDate, subtractDays } from '../utils/dateUtils';
import { formatPercent, formatUsdPrice, NO_VALUE } from '../utils/format';
import { LoadError } from '../components/common/LoadError';
import { closeOf } from '../components/charts/backtest/shared/prices';
import { staleTimes } from '@services/queryKeys';

const Home: React.FC = () => {
  // 시총 상위 5개
  const { data: topStocksRaw, isError: topStocksFailed, refetch: refetchTopStocks } = useQuery({
    queryKey: ['home', 'topStocks'],
    queryFn: async () => {
      const res = await stockApi.getAllStocksWithPrices(0, 5);
      const content = res.data?.content ?? [];
      return content
        .filter((s) => s.available !== false && s.currentPrice != null)
        .map((s) => ({
          symbol: s.symbol as string,
          name: (s.name || s.symbol) as string,
          currentPrice: s.currentPrice as number,
        }));
    },
    staleTime: staleTimes.recent,
  });

  const topStocks: { symbol: string; name: string; currentPrice: number }[] = topStocksRaw ?? [];
  const topSymbol = topStocks[0]?.symbol;
  const listStocks = topStocks.slice(1, 5); // #2~5

  // 등락률
  const { data: prices } = useQuery({
    queryKey: ['home', 'prices', topStocks.map(s => s.symbol)],
    queryFn: async () => {
      const symbols = topStocks.map(s => s.symbol);
      const res = await stockApi.getCurrentPrices(symbols);
      return res.data as Record<string, { changePercent: number }>;
    },
    enabled: topStocks.length > 0,
    staleTime: staleTimes.recent,
  });

  // 스파크라인용 OHLC (최근 30일)
  const { data: ohlcRaw } = useQuery({
    queryKey: ['home', 'ohlc', topSymbol],
    queryFn: async () => {
      const end = getTodayString();
      const res = await stockApi.getOHLCData(topSymbol!, subtractDays(end, 45), end);
      return (res.data ?? []) as OHLCData[];
    },
    enabled: !!topSymbol,
    staleTime: staleTimes.chart,
  });

  // SVG 스파크라인 path 생성
  const sparkPath = useMemo(() => {
    if (!ohlcRaw || ohlcRaw.length < 2) return null;
    const recent = ohlcRaw.slice(-25);
    const closes = recent.map(closeOf);
    const min = Math.min(...closes);
    const max = Math.max(...closes);
    const range = max - min || 1;
    const n = closes.length;
    const pts = closes.map((c, i) => {
      const x = (i / (n - 1)) * 320;
      const y = 60 - ((c - min) / range) * 52 + 4;
      return `${x.toFixed(1)},${y.toFixed(1)}`;
    });
    const line = `M${pts[0]} ` + pts.slice(1).map(p => `L${p}`).join(' ');
    const area = `${line} L320,64 L0,64 Z`;
    return { line, area };
  }, [ohlcRaw]);

  // 일간 등락률: OHLC 최신일 종가 vs 직전일 종가
  const topChange = useMemo(() => {
    if (!ohlcRaw || ohlcRaw.length < 2) return null;
    const last = ohlcRaw[ohlcRaw.length - 1];
    const prev = ohlcRaw[ohlcRaw.length - 2];
    const lastClose = closeOf(last);
    const prevClose = closeOf(prev);
    if (!prevClose) return null;
    return ((lastClose - prevClose) / prevClose) * 100;
  }, [ohlcRaw]);

  const topUp = topChange === null ? true : topChange >= 0;
  // 꼬리표와 같은 수익 · 손실 색(테마마다 바뀜)
  const sparkColor = topUp ? 'rgb(var(--gain))' : 'rgb(var(--loss))';

  // 데이터 기준 날짜 (OHLC 마지막 데이터)
  const dataDate = useMemo(() => {
    if (!ohlcRaw || ohlcRaw.length === 0) return null;
    const last = ohlcRaw[ohlcRaw.length - 1].date;
    if (!last) return null;
    const d = parseLocalDate(last);
    return d.toLocaleDateString('ko-KR', { month: 'long', day: 'numeric' });
  }, [ohlcRaw]);

  return (
    <div className="min-h-screen bg-canvas">

      {/* 히어로 섹션 */}
      <section className="max-w-7xl mx-auto px-4 sm:px-6 lg:px-8 pt-16 pb-12 grid grid-cols-1 lg:grid-cols-2 gap-16 items-center">

        {/* 좌측 */}
        <div>
          <div className="inline-flex items-center gap-2 text-[12px] font-semibold text-brand uppercase tracking-wide mb-5">
            <span className="w-1.5 h-1.5 rounded-full bg-brand" />
            매일 종가 갱신
          </div>
          <h1 className="text-5xl sm:text-[56px] font-extrabold tracking-[-2.5px] leading-[1.08] text-tx-1 mb-5">
            투자 전략,<br />
            <span className="text-tx-3 font-bold">직접 검증하세요</span>
          </h1>
          <p className="text-[15.5px] text-tx-2 leading-[1.7] mb-8 max-w-[420px]">
            미국 주식을 과거 시세로 모의 매매해 보고, 백테스트로<br />
            전략 성과를 데이터로 확인하세요.
          </p>
          <div className="flex flex-wrap gap-2.5">
            <Link
              to="/stocks"
              className="inline-block px-5 py-[11px] rounded-[9px] text-[14px] font-semibold border border-line-strong text-tx-1 hover:border-brand hover:text-brand transition-all"
            >
              종목 둘러보기
            </Link>
            <Link
              to="/trading"
              className="inline-block px-5 py-[11px] rounded-[9px] text-[14px] font-semibold border border-line-strong text-tx-1 hover:border-brand hover:text-brand transition-all"
            >
              매매 해보기
            </Link>
            <Link
              to="/backtest"
              className="inline-block px-5 py-[11px] rounded-[9px] text-[14px] font-semibold border border-line-strong text-tx-1 hover:border-brand hover:text-brand transition-all"
            >
              백테스트 해보기
            </Link>
          </div>
        </div>

        {/* 우측: 미니 대시보드 */}
        <div className="hidden lg:block">
          <div className="bg-surface border border-line rounded-[16px] p-5 shadow-panel">
            <div className="flex items-center justify-between mb-3">
              <span className="text-[13px] font-bold text-tx-1">
                {topSymbol && dataDate ? `${topSymbol} · ${dataDate} 종가` : topSymbol || '시총 1위'}
              </span>
              <span className={`text-[11.5px] font-semibold px-2 py-0.5 rounded-[5px] ${topUp ? 'text-gain bg-gain/10' : 'text-loss bg-loss/10'}`}>
                {topChange !== null ? `${topUp ? '▲' : '▼'} ${formatPercent(Math.abs(topChange))}` : NO_VALUE}
              </span>
            </div>

            {topStocksFailed && (
              <LoadError className="mb-3" message="시세를 불러오지 못했습니다" onRetry={() => void refetchTopStocks()} />
            )}

            {/* 스파크라인 */}
            <svg viewBox="0 0 320 64" className="w-full mb-4" preserveAspectRatio="none">
              <defs>
                <linearGradient id="sg" x1="0" y1="0" x2="0" y2="1">
                  <stop offset="0%" stopColor={sparkColor} stopOpacity="0.15" />
                  <stop offset="100%" stopColor={sparkColor} stopOpacity="0" />
                </linearGradient>
              </defs>
              {sparkPath ? (
                <>
                  <path d={sparkPath.area} fill="url(#sg)" />
                  <path d={sparkPath.line} fill="none" stroke={sparkColor} strokeWidth="2" strokeLinecap="round" strokeLinejoin="round" />
                </>
              ) : (
                /* 로딩 중 플레이스홀더 */
                <>
                  <path d="M0,52 L80,38 L160,30 L240,14 L320,4 L320,64 L0,64 Z" fill="url(#sg)" />
                  <path d="M0,52 L80,38 L160,30 L240,14 L320,4" fill="none" stroke={sparkColor} strokeWidth="2" strokeLinecap="round" strokeLinejoin="round" />
                </>
              )}
            </svg>

            <div className="flex flex-col gap-2">
              {(listStocks.length > 0 ? listStocks : [
                { symbol: 'AAPL', name: 'Apple Inc.', currentPrice: 0 },
                { symbol: 'MSFT', name: 'Microsoft', currentPrice: 0 },
                { symbol: 'GOOGL', name: 'Alphabet', currentPrice: 0 },
                { symbol: 'AMZN', name: 'Amazon', currentPrice: 0 },
              ]).map((s) => {
                const cp = prices?.[s.symbol]?.changePercent ?? null;
                const up = cp !== null && cp >= 0;
                // 등락률을 못 받았으면 색 없이
                const tone = cp === null ? { dot: 'bg-tx-3', text: 'text-tx-3' } : up ? { dot: 'bg-gain', text: 'text-gain' } : { dot: 'bg-loss', text: 'text-loss' };
                return (
                  <Link key={s.symbol} to={`/charts/${s.symbol}`} className="flex items-center justify-between px-3 py-2.5 bg-surface/50 rounded-[9px] border border-line/50 hover:border-brand/30 transition-colors">
                    <div className="flex items-center gap-2.5">
                      <span className={`w-2 h-2 rounded-full ${tone.dot}`} />
                      <div>
                        <div className="text-[13px] font-bold text-tx-1 leading-tight">{s.symbol}</div>
                        <div className="text-[11px] text-tx-3 leading-tight">{s.name}</div>
                      </div>
                    </div>
                    <div className="text-right">
                      <div className="text-[13px] font-semibold text-tx-1">
                        {s.currentPrice > 0 ? formatUsdPrice(s.currentPrice) : NO_VALUE}
                      </div>
                      <div className={`text-[11.5px] font-semibold ${tone.text}`}>
                        {cp !== null ? `${up ? '▲' : '▼'} ${formatPercent(Math.abs(cp))}` : NO_VALUE}
                      </div>
                    </div>
                  </Link>
                );
              })}
            </div>
          </div>
        </div>
      </section>
      <section className="max-w-7xl mx-auto px-4 sm:px-6 lg:px-8 pb-20">
        <p className="text-[11px] font-bold tracking-[1px] uppercase text-tx-3 mb-6">플랫폼 기능</p>

        <div className="grid grid-cols-1 sm:grid-cols-3 sm:grid-rows-[240px_140px] gap-3">

          {/* 차트 — 2칸 */}
          <Link
            className="sm:col-span-2 bg-surface border border-line rounded-card p-6 hover:border-line-strong hover:shadow-card-hover transition-all flex flex-col justify-between gap-4"
            to="/charts/AAPL"
          >
            <div>
              <p className="text-[10.5px] font-bold uppercase tracking-wide text-tx-3 mb-2">Chart</p>
              <p className="text-[17px] font-bold tracking-tight text-tx-1">캔들스틱 차트 분석</p>
              <p className="text-[13px] text-tx-2 mt-1">OHLC 데이터 · 이동평균선 · 거래량</p>
            </div>
            <div className="flex items-end gap-1 h-12">
              {[30,50,80,60,40,90,70,35,55,75,85,45,95,65,50,40,60,78].map((h, i) => (
                <div
                  key={i}
                  className={`flex-1 rounded-sm ${i % 3 === 0 ? 'bg-hover' : i % 3 === 1 ? 'bg-brand/60' : 'bg-brand'}`}
                  style={{ height: `${h}%` }}
                />
              ))}
            </div>
          </Link>

          {/* 백테스트 */}
          <Link
            className="bg-elevated border border-line-strong rounded-card p-6 hover:bg-hover transition-all flex flex-col justify-between gap-4"
            to="/backtest"
          >
            <div>
              <p className="text-[10.5px] font-bold uppercase tracking-wide text-tx-2 mb-2">Backtest</p>
              <p className="text-[17px] font-bold text-tx-1 tracking-tight">전략 백테스트</p>
              <p className="text-[13px] text-tx-2 mt-1">종목 · 기간 · 전략 설정</p>
            </div>
            <svg viewBox="0 0 160 60" className="w-full" preserveAspectRatio="none">
              <path d="M0,55 L26,46 L53,38 L80,26 L106,18 L133,10 L160,4" fill="none" stroke="#10B981" strokeWidth="2" strokeLinecap="round" />
              <path d="M0,55 L26,50 L53,45 L80,36 L106,30 L133,22 L160,16" fill="none" stroke="#6EE7B7" strokeWidth="1.5" strokeLinecap="round" opacity="0.6" />
              <path d="M0,55 L26,53 L53,50 L80,45 L106,42 L133,37 L160,33" fill="none" stroke="rgba(255,255,255,0.2)" strokeWidth="1.5" strokeLinecap="round" />
            </svg>
          </Link>

          {/* 2행 — 3열 */}
          <Link
            className="bg-surface border border-line rounded-card p-5 hover:border-line-strong hover:shadow-card-hover transition-all flex flex-col justify-between gap-4"
            to="/trading"
          >
            <p className="text-[10.5px] font-bold uppercase tracking-wide text-tx-3">Trading</p>
            <div>
              <p className="text-[16px] font-bold tracking-tight text-tx-1">모의 매매</p>
              <p className="text-[12.5px] text-tx-2 mt-1">과거 날짜를 골라 그날 시가 · 고가 · 저가 · 종가나 지정가로 체결</p>
            </div>
          </Link>

          <Link
            className="bg-brand-bg border border-brand-border rounded-card p-5 hover:shadow-card-hover transition-all flex flex-col justify-between gap-4"
            to="/portfolio"
          >
            <p className="text-[10.5px] font-bold uppercase tracking-wide text-brand">Portfolio</p>
            <div>
              <p className="text-[16px] font-bold tracking-tight text-brand-light">포트폴리오</p>
              <p className="text-[12.5px] text-tx-2 mt-1">보유 종목 현황 분석</p>
            </div>
          </Link>

          <Link
            className="bg-surface border border-line rounded-card p-5 hover:border-line-strong hover:shadow-card-hover transition-all flex flex-col justify-between gap-4"
            to="/account"
          >
            <p className="text-[10.5px] font-bold uppercase tracking-wide text-tx-3">Account</p>
            <div>
              <p className="text-[16px] font-bold tracking-tight text-tx-1">계좌 관리</p>
              <p className="text-[12.5px] text-tx-2 mt-1">KRW · USD 동시 사용</p>
            </div>
          </Link>

        </div>
      </section>

    </div>
  );
};

export default Home;
