import { Search, Sparkles, TrendingDown, TrendingUp } from 'lucide-react';
import type { PriceSummary } from './priceSummary';
import { gainLossClass, gainLossTone } from '../../../utils/gainLoss';
import { formatPercent, formatSigned, formatNumber, formatUsd, formatUsdPrice } from '../../../utils/format';
import { parseLocalDate } from '../../../utils/dateUtils';

interface ChartHeaderProps {
  symbol: string;
  companyName: string;
  // 로딩 중이거나 캔들이 없으면 null(가격 줄 숨김)
  summary: PriceSummary | null;
  onSearch: () => void;
  onAiAnalysis: () => void;
  // 있으면 이 종목으로 모의 매매 · 백테스트로 가는 단추
  onTrade?: () => void;
  onBacktest?: () => void;
}

const LINK_BUTTON =
  'px-3 py-1.5 border border-line-strong text-tx-1 rounded-lg hover:bg-brand-bg transition-colors text-sm font-semibold shrink-0';

const formatDay = (time: string) =>
  parseLocalDate(time).toLocaleDateString('ko-KR', { year: 'numeric', month: '2-digit', day: '2-digit' });

const PriceBlock = ({ summary: { last, change, changePercent } }: { summary: PriceSummary }) => (
  <div className="mt-3 space-y-1.5">
    <div className="flex flex-wrap items-baseline gap-x-3 gap-y-1">
      <span className="text-3xl md:text-4xl font-bold text-tx-1">{formatUsdPrice(last.close)}</span>
      {change !== null && (
        <span className={`flex items-center gap-1 text-base md:text-xl font-semibold ${gainLossClass(change)}`}>
          {gainLossTone(change) === 'loss' ? (
            <TrendingDown className="w-4 h-4 md:w-5 md:h-5" />
          ) : (
            <TrendingUp className="w-4 h-4 md:w-5 md:h-5" />
          )}
          <span>
            {formatSigned(change, last.close < 1 ? formatUsdPrice : formatUsd)} ({formatSigned(changePercent, formatPercent)})
          </span>
        </span>
      )}
    </div>
    <p className="text-xs text-tx-3">
      {change !== null && '전일 종가 대비 · '}
      {formatDay(last.time)} 종가 기준
    </p>
    <div className="grid grid-cols-4 gap-2 md:gap-6 max-w-lg">
      <div>
        <p className="text-[10px] md:text-xs text-tx-2 mb-0.5">시가</p>
        <p className="text-xs md:text-sm font-semibold text-tx-1">{formatUsdPrice(last.open)}</p>
      </div>
      <div>
        <p className="text-[10px] md:text-xs text-tx-2 mb-0.5">고가</p>
        <p className="text-xs md:text-sm font-semibold text-gain">{formatUsdPrice(last.high)}</p>
      </div>
      <div>
        <p className="text-[10px] md:text-xs text-tx-2 mb-0.5">저가</p>
        <p className="text-xs md:text-sm font-semibold text-loss">{formatUsdPrice(last.low)}</p>
      </div>
      <div>
        <p className="text-[10px] md:text-xs text-tx-2 mb-0.5">거래량</p>
        <p className="text-xs md:text-sm font-semibold text-tx-1">{formatNumber(last.volume ?? 0)}</p>
      </div>
    </div>
  </div>
);

// 검색 · 종목 · AI 분석 · 모의 매매 · 백테스트 줄과 마지막 캔들 가격
export const ChartHeader = ({ symbol, companyName, summary, onSearch, onAiAnalysis, onTrade, onBacktest }: ChartHeaderProps) => (
  <div className="min-w-0">
    {/* AI 버튼은 종목 이름 뒤(검색 버튼과 떨어지게, 좁은 화면은 단추들이 다음 줄) */}
    <div className="flex flex-wrap items-center gap-x-3 gap-y-2">
      <div className="flex items-center gap-3 min-w-0">
        <button
          type="button"
          onClick={onSearch}
          title="종목 변경"
          aria-label="종목 변경"
          className="p-2 rounded-lg bg-brand-bg hover:bg-brand/20 transition-colors shrink-0"
        >
          <Search className="w-5 h-5 text-brand" />
        </button>
        <div className="min-w-0">
          <h1 className="text-3xl md:text-4xl font-bold text-tx-1 leading-tight">{symbol}</h1>
          {companyName && <p className="text-sm text-tx-2 truncate">{companyName}</p>}
        </div>
      </div>
      <div className="flex flex-wrap items-center gap-3">
        <button
          type="button"
          onClick={onAiAnalysis}
          title={`${symbol} AI 기술 분석`}
          className="flex items-center gap-1.5 px-3 py-1.5 border border-brand text-brand rounded-lg hover:bg-brand-bg transition-colors text-sm font-semibold shrink-0"
        >
          <Sparkles className="w-4 h-4" />
          AI 분석
        </button>
        {onTrade && (
          <button type="button" onClick={onTrade} className={LINK_BUTTON}>
            모의 매매
          </button>
        )}
        {onBacktest && (
          <button type="button" onClick={onBacktest} className={LINK_BUTTON}>
            백테스트
          </button>
        )}
      </div>
    </div>
    {summary && <PriceBlock summary={summary} />}
  </div>
);
