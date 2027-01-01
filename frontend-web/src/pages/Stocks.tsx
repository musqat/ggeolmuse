import React from 'react';
import { keepPreviousData, useQuery } from '@tanstack/react-query';
import { Link, useNavigate, useSearchParams } from 'react-router-dom';
import { stockApi, type StockSort } from '../services/api';
import { formatMarketCap, formatPercent, formatUsdPrice } from '../utils/format';
import { Spinner } from '../components/common/Spinner';
import { StockLogo } from '../components/common/StockLogo';
import {
  ROW_CARD_BODY,
  ROW_CARD_CELL,
  ROW_CARD_HEAD,
  ROW_CARD_ROW,
  ROW_CARD_TABLE,
  ROW_CARD_TITLE,
} from '../components/common/rowCards';
import { staleTimes } from '../services/queryKeys';
import { parseLocalDate } from '../utils/dateUtils';

const CELL = `${ROW_CARD_CELL} sm:py-3 sm:px-4`;

interface StockSymbol {
  symbol: string;
  name: string;
  marketCap?: number;
  currentPrice?: number;
  latestDate?: string;
  assetType?: string;
  dividendYieldPercent?: number | null;
}

type AssetFilter = 'ALL' | 'EQUITY' | 'ETF';

const Stocks: React.FC = () => {
  const navigate = useNavigate();
  // 페이지 · 종류 · 정렬은 주소에 두어 종목을 보고 돌아와도 그대로(기본값은 주소에서 뺌)
  const [params, setParams] = useSearchParams();
  const page = Number(params.get('page'));
  const currentPage = Number.isInteger(page) && page > 1 ? page - 1 : 0; // 0부터 세는 페이지
  const type = params.get('type');
  const assetFilter: AssetFilter = type === 'EQUITY' || type === 'ETF' ? type : 'ALL';
  const sort: StockSort = params.get('sort') === 'dividendYield' ? 'dividendYield' : 'marketCap';

  const show = (next: { page: number; filter: AssetFilter; sort: StockSort }) => {
    setParams(
      {
        ...(next.page > 0 ? { page: String(next.page + 1) } : {}),
        ...(next.filter !== 'ALL' ? { type: next.filter } : {}),
        ...(next.sort !== 'marketCap' ? { sort: next.sort } : {}),
      },
      { replace: true }
    );
  };

  const PAGE_SIZE = 50;

  // 종목 목록(페이지 · 필터 · 정렬이 바뀌면 받는 동안 앞 목록을 그대로 보임)
  const {
    data: stocksResponse,
    isLoading: loading,
    isPlaceholderData: refreshing,
    error: queryError
  } = useQuery({
    queryKey: ['stocks', 'list', currentPage, assetFilter, sort],
    queryFn: async () => {
      const response = await stockApi.getAllStocksWithPrices(
        currentPage,
        PAGE_SIZE,
        assetFilter === 'ALL' ? undefined : assetFilter,
        sort
      );
      return response.data;
    },
    staleTime: staleTimes.recent,
    placeholderData: keepPreviousData,
  });

  // 응답 데이터 파싱
  const stocks = Array.isArray(stocksResponse?.content) ? stocksResponse.content : [];
  const symbols: StockSymbol[] = stocks
    .filter((stock) => stock.available !== false && stock.currentPrice != null)
    .map((stock) => ({
      symbol: stock.symbol,
      name: stock.name || stock.symbol,
      marketCap: stock.marketCap,
      currentPrice: stock.currentPrice,
      latestDate: stock.date,
      assetType: stock.assetType || 'EQUITY',
      dividendYieldPercent: stock.dividendYieldPercent
    }));
  // 목록에서 가장 늦은 시세 날짜
  const latestDate = symbols.reduce<string | undefined>(
    (latest, s) => (s.latestDate && (!latest || s.latestDate > latest) ? s.latestDate : latest),
    undefined
  );
  const totalPages = stocksResponse?.totalPages || 0;
  const totalElements = stocksResponse?.totalElements || 0;
  const error = queryError ? '종목 목록을 불러오는데 실패했습니다.' : null;

  // 필터 변경 시 페이지 초기화
  const handleFilterChange = (newFilter: AssetFilter) => {
    show({ page: 0, filter: newFilter, sort });
  };

  // 정렬 변경 시 첫 페이지로
  const handleSortChange = (newSort: StockSort) => {
    show({ page: 0, filter: assetFilter, sort: newSort });
  };

  // 페이지 변경 시
  const handlePageChange = (page: number) => {
    show({ page, filter: assetFilter, sort });
    window.scrollTo({ top: 0, behavior: 'smooth' });
  };

  const handleSymbolClick = (symbol: string) => {
    navigate(`/charts/${symbol}`);
  };

  if (loading && symbols.length === 0) {
    return (
      <div className="min-h-screen flex items-center justify-center">
        <div className="text-center">
          <Spinner className="mx-auto mb-4" />
          <p className="text-tx-2 text-lg">시장 데이터를 불러오는 중입니다...</p>
          <p className="text-tx-3 text-sm mt-2">잠시만 기다려주세요</p>
        </div>
      </div>
    );
  }

  if (error) {
    return (
      <div className="min-h-screen flex items-center justify-center">
        <div className="text-center">
          <div className="text-danger text-xl mb-4">{error}</div>
          <button
            onClick={() => window.location.reload()}
            className="bg-brand text-brand-ink px-4 py-2 rounded-md hover:bg-brand-dark"
          >
            다시 시도
          </button>
        </div>
      </div>
    );
  }

  return (
    <div className="max-w-7xl mx-auto px-4 py-6">
      {/* 지원 종목 섹션 */}
      <div className="bg-surface rounded-xl shadow-sm border border-line/50 p-6 mb-8">
        <div className="flex items-center justify-between mb-6">
          <h2 className="text-2xl font-bold text-tx-1 flex items-center gap-3">
            지원 종목 ({totalElements}개)
          </h2>
          {latestDate && (
            <div className="text-sm text-tx-2">
              데이터 갱신: {parseLocalDate(latestDate).toLocaleDateString('ko-KR', { year: 'numeric', month: 'long', day: 'numeric' })}
            </div>
          )}
        </div>

        {/* 필터 */}
        <div className="flex flex-col md:flex-row md:items-center md:justify-between gap-4 mb-6">
          {/* 필터 버튼 */}
          <div className="flex space-x-2">
          <button
            aria-pressed={assetFilter === 'ALL'}
            onClick={() => handleFilterChange('ALL')}
            className={`px-4 py-2 rounded-lg text-sm font-medium transition-colors ${
              assetFilter === 'ALL'
                ? 'bg-brand text-brand-ink'
                : 'bg-elevated text-tx-1 hover:bg-hover'
            }`}
          >
            전체
          </button>
          <button
            aria-pressed={assetFilter === 'EQUITY'}
            onClick={() => handleFilterChange('EQUITY')}
            className={`px-4 py-2 rounded-lg text-sm font-medium transition-colors ${
              assetFilter === 'EQUITY'
                ? 'bg-brand text-brand-ink'
                : 'bg-elevated text-tx-1 hover:bg-hover'
            }`}
          >
            주식
          </button>
          <button
            aria-pressed={assetFilter === 'ETF'}
            onClick={() => handleFilterChange('ETF')}
            className={`px-4 py-2 rounded-lg text-sm font-medium transition-colors ${
              assetFilter === 'ETF'
                ? 'bg-brand text-brand-ink'
                : 'bg-elevated text-tx-1 hover:bg-hover'
            }`}
          >
            ETF
          </button>
          </div>

          <select
            aria-label="정렬"
            value={sort}
            onChange={(e) => handleSortChange(e.target.value as StockSort)}
            className="px-3 py-2 border border-line-strong rounded-lg text-sm bg-surface text-tx-1 focus:ring-2 focus:ring-brand"
          >
            <option value="marketCap">시가총액 큰 순</option>
            <option value="dividendYield">배당수익률 높은 순</option>
          </select>
        </div>

        <div className="overflow-x-auto">
          <table aria-busy={refreshing} className={`${ROW_CARD_TABLE} transition-opacity ${refreshing ? 'opacity-50' : ''}`}>
            <thead className={ROW_CARD_HEAD}>
              <tr className="border-b border-line">
                <th className="text-left py-3 px-4 text-sm font-semibold text-tx-1">이름</th>
                <th className="text-left py-3 px-4 text-sm font-semibold text-tx-1">티커</th>
                <th className="text-right py-3 px-4 text-sm font-semibold text-tx-1">주가</th>
                <th className="text-right py-3 px-4 text-sm font-semibold text-tx-1">시가총액</th>
                <th className="text-right py-3 px-4 text-sm font-semibold text-tx-1">배당수익률</th>
              </tr>
            </thead>
            <tbody className={ROW_CARD_BODY}>
              {symbols.map((stock) => (
                // 줄 어디를 눌러도 차트로(키보드 · 새 탭은 이름 칸 링크), 휴대폰 너비는 줄마다 카드
                <tr
                  key={stock.symbol}
                  onClick={() => handleSymbolClick(stock.symbol)}
                  className={`${ROW_CARD_ROW} sm:border-b sm:border-line/50 hover:bg-brand-bg cursor-pointer transition-colors`}
                >
                  <td className={`${ROW_CARD_TITLE} sm:py-3 sm:px-4`}>
                    <Link
                      to={`/charts/${stock.symbol}`}
                      onClick={(event) => event.stopPropagation()}
                      className="flex items-center space-x-3"
                    >
                      <StockLogo symbol={stock.symbol} />
                      <span className="text-sm text-tx-1">{stock.name}</span>
                    </Link>
                  </td>
                  <td className={`${CELL} sm:text-left`} data-label="티커">
                    <span className="font-semibold text-tx-1">{stock.symbol}</span>
                  </td>
                  <td className={CELL} data-label="주가">
                    <span className="text-tx-1">
                      {stock.currentPrice ? formatUsdPrice(stock.currentPrice) : '-'}
                    </span>
                  </td>
                  <td className={`${CELL} text-tx-2`} data-label="시가총액">
                    {formatMarketCap(stock.marketCap, 1)}
                  </td>
                  <td className={`${CELL} text-tx-2`} data-label="배당수익률">
                    {stock.dividendYieldPercent != null ? formatPercent(stock.dividendYieldPercent) : '-'}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>

        {/* 페이지네이션 */}
        {totalPages > 1 && (
          <div className="flex flex-wrap justify-center items-center gap-1 sm:gap-2 mt-6">
            {/* 이전 버튼 */}
            <button
              onClick={() => handlePageChange(currentPage - 1)}
              disabled={currentPage === 0}
              className="px-3 py-2 border border-line-strong rounded-lg text-sm font-medium hover:bg-surface/50 disabled:opacity-50 disabled:cursor-not-allowed transition-colors"
            >
              이전
            </button>

            {/* 페이지 번호 */}
            {[...Array(Math.min(totalPages, 10))].map((_, i) => {
              // 현재 페이지 근처의 페이지만 표시
              const pageNumber = (() => {
                if (totalPages <= 10) return i;
                if (currentPage < 5) return i;
                if (currentPage > totalPages - 6) return totalPages - 10 + i;
                return currentPage - 4 + i;
              })();

              if (pageNumber < 0 || pageNumber >= totalPages) return null;
              // 휴대폰 너비는 현재 페이지 앞뒤까지 셋만
              const firstNear = Math.max(0, Math.min(currentPage - 1, totalPages - 3));
              const near = pageNumber >= firstNear && pageNumber < firstNear + 3;

              return (
                <button
                  key={pageNumber}
                  onClick={() => handlePageChange(pageNumber)}
                  aria-current={currentPage === pageNumber ? 'page' : undefined}
                  className={`${near ? '' : 'hidden sm:block '}px-2.5 sm:px-3 py-2 rounded-lg text-sm font-medium transition-colors ${
                    currentPage === pageNumber
                      ? 'bg-brand text-brand-ink'
                      : 'border border-line-strong hover:bg-surface/50'
                  }`}
                >
                  {pageNumber + 1}
                </button>
              );
            })}

            {/* 다음 버튼 */}
            <button
              onClick={() => handlePageChange(currentPage + 1)}
              disabled={currentPage >= totalPages - 1}
              className="px-3 py-2 border border-line-strong rounded-lg text-sm font-medium hover:bg-surface/50 disabled:opacity-50 disabled:cursor-not-allowed transition-colors"
            >
              다음
            </button>
          </div>
        )}
      </div>
    </div>
  );
};

export default Stocks;
