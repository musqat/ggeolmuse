import { useEffect, useRef, useState } from 'react';
import { RefreshCw, Trash2, DollarSign, TrendingUp, ArrowUpDown, ChevronLeft, ChevronRight, Pencil, Check, X, PlusCircle, Undo2 } from 'lucide-react';
import type { Asset, AssetListStatus, InactiveReason } from '@services/adminApi';
import { formatMarketCap, formatNumber, formatUsd, NO_VALUE } from '../../utils/format';
import { SOLID_BUTTON } from '@/styles/buttons';

interface AssetListSectionProps {
  assets: Asset[];
  loading: boolean;
  onRefresh: () => void;
  onDelete: (symbol: string) => void;
  onRestore: (symbol: string) => void;
  // 보는 목록 탭(상장 · 상장폐지 · 제외)
  listStatus: AssetListStatus;
  onListStatusChange: (status: AssetListStatus) => void;
  onBulkDelete: (symbols: string[]) => void;
  onBulkRestore: (symbols: string[]) => void;
  onUpdatePrice: (symbol: string) => void;
  onUpdateMarketCap: (symbol: string) => void;
  onUpdateName: (symbol: string, name: string) => Promise<boolean> | void;
  onUpdateAllPrices: () => void;
  onUpdateAllMarketCaps: () => void;
  onCollectNewSymbols: () => void;
  // 페이지 이동
  currentPage: number;
  pageSize: number;
  totalPages: number;
  totalElements: number;
  sortBy: string;
  sortDirection: 'asc' | 'desc';
  onPageChange: (page: number) => void;
  onPageSizeChange: (size: number) => void;
  onSortChange: (field: string, direction: 'asc' | 'desc') => void;
  // 여러 개 고르기
  selected: Set<string>;
  onToggleOne: (symbol: string) => void;
  onToggleAll: (symbols: string[]) => void;
  // 검색 모드 (검색 결과 표시 — 페이지네이션 숨김)
  searchMode?: boolean;
}

// 목록 탭과 제목
const LIST_TABS: { status: AssetListStatus; label: string; title: string }[] = [
  { status: 'LISTED', label: '상장', title: '등록된 심볼 목록' },
  { status: 'DELISTED', label: '상장폐지', title: '상장폐지 심볼 목록' },
  { status: 'EXCLUDED', label: '제외(이름 규칙 · 거래량 적음)', title: '제외 심볼 목록' },
];

// 비활성 이유 글자
const REASON_LABEL: Record<InactiveReason, string> = {
  DELISTED: '상장폐지',
  NO_CANDLES: '시세 끊김',
  ADMIN_DELETED: '관리자 삭제',
  NAME_RULE: '이름 규칙',
  LOW_VOLUME: '거래량 적음',
};

interface SortHeaderProps {
  field: string;
  label: string;
  sortBy: string;
  sortDirection: 'asc' | 'desc';
  onSort: (field: string) => void;
}

// 누르면 그 열로 정렬하는 머리칸(지금 정렬한 열은 aria-sort 로 방향을 알림)
function SortHeader({ field, label, sortBy, sortDirection, onSort }: SortHeaderProps) {
  return (
    <th
      aria-sort={sortBy === field ? (sortDirection === 'desc' ? 'descending' : 'ascending') : undefined}
      className="px-6 py-3 text-left text-xs font-medium text-tx-2 uppercase tracking-wider hover:bg-elevated transition"
    >
      <button type="button" onClick={() => onSort(field)} className="flex items-center gap-1 uppercase tracking-wider">
        {label}
        {sortBy === field && (
          <ArrowUpDown className={`w-4 h-4 ${sortDirection === 'desc'?'rotate-180':''}`} />
        )}
      </button>
    </th>
  );
}

export default function AssetListSection({
  assets,
  loading,
  onRefresh,
  onDelete,
  onRestore,
  listStatus,
  onListStatusChange,
  onBulkDelete,
  onBulkRestore,
  onUpdatePrice,
  onUpdateMarketCap,
  onUpdateName,
  onUpdateAllPrices,
  onUpdateAllMarketCaps,
  onCollectNewSymbols,
  currentPage,
  pageSize,
  totalPages,
  totalElements,
  sortBy,
  sortDirection,
  onPageChange,
  onPageSizeChange,
  onSortChange,
  selected,
  onToggleOne,
  onToggleAll,
  searchMode = false,
}: AssetListSectionProps) {
  const listActive = listStatus === 'LISTED';
  const listTitle = LIST_TABS.find(t => t.status === listStatus)?.title;
  // 상장 종목인지(검색 결과는 탭과 상관없이 섞여 종목 값으로 봄)
  const isListed = (asset: Asset) => asset.active ?? listActive;
  const showReason = searchMode ? assets.some(a => !isListed(a)) : !listActive;
  const picked = assets.filter(a => selected.has(a.symbol));
  const toDelete = picked.filter(isListed).map(a => a.symbol);
  const toRestore = picked.filter(a => !isListed(a)).map(a => a.symbol);
  const currentSymbols = assets.map(a => a.symbol);
  const allSelected = currentSymbols.length > 0 && currentSymbols.every(s => selected.has(s));

  // 이름 인라인 편집 상태
  const [editingSymbol, setEditingSymbol] = useState<string | null>(null);
  const [editName, setEditName] = useState('');
  const editInput = useRef<HTMLInputElement>(null);

  // 이름 수정을 누르면 그 칸으로 포커스
  useEffect(() => {
    if (editingSymbol) editInput.current?.focus();
  }, [editingSymbol]);

  const startEdit = (asset: Asset) => {
    setEditingSymbol(asset.symbol);
    setEditName(asset.name ?? '');
  };

  const cancelEdit = () => {
    setEditingSymbol(null);
    setEditName('');
  };

  const saveEdit = async (symbol: string) => {
    const ok = await onUpdateName(symbol, editName);
    if (ok !== false) cancelEdit();
  };

  const handleSort = (field: string) => {
    if (sortBy === field) {
      // 같은 칸이면 방향만 바꿈
      onSortChange(field, sortDirection === 'asc' ? 'desc' : 'asc');
    } else {
      // 다른 칸이면 오름차순부터
      onSortChange(field, 'asc');
    }
  };
  const sortProps = { sortBy, sortDirection, onSort: handleSort };

  const formatDate = (date?: string) => {
    if (!date) return NO_VALUE;
    return date;
  };

  const pageNumbers: number[] = [];
  const maxPagesToShow = 5;
  let startPage = Math.max(0, currentPage - Math.floor(maxPagesToShow / 2));
  const endPage = Math.min(totalPages - 1, startPage + maxPagesToShow - 1);

  if (endPage - startPage < maxPagesToShow - 1) {
    startPage = Math.max(0, endPage - maxPagesToShow + 1);
  }

  for (let i = startPage; i <= endPage; i++) {
    pageNumbers.push(i);
  }

  return (
    <div className="bg-surface rounded-lg shadow-md p-6">
      <div className="flex items-center justify-between mb-4">
        <div>
          <h2 className="text-xl font-semibold">
            {searchMode ? '검색 결과' : listTitle}
          </h2>
          <p className="text-sm text-tx-2 mt-1">
            {searchMode
              ? `${assets.length}개`
              : totalElements === 0
              ? '전체 0개'
              : `전체 ${formatNumber(totalElements)}개 중 ${currentPage * pageSize + 1}-${Math.min((currentPage + 1) * pageSize, totalElements)} 표시`}
          </p>
          {!searchMode && (
            <div className="mt-3 inline-flex rounded-lg border border-line-strong overflow-hidden text-sm">
              {LIST_TABS.map(tab => (
                <button
                  key={tab.status}
                  onClick={() => onListStatusChange(tab.status)}
                  disabled={loading}
                  aria-pressed={listStatus === tab.status}
                  className={`px-3 py-1.5 transition disabled:opacity-50 ${listStatus === tab.status ? 'bg-brand text-brand-ink' : 'text-tx-2 hover:bg-hover'}`}
                >
                  {tab.label}
                </button>
              ))}
            </div>
          )}
        </div>
        <div className="flex items-center gap-4">
          {!searchMode && (
            <div className="flex items-center gap-2">
              <label htmlFor="asset-page-size" className="text-sm text-tx-2">페이지당:</label>
              <select
                id="asset-page-size"
                value={pageSize}
                onChange={(e) => onPageSizeChange(Number(e.target.value))}
                className="px-3 py-1 border rounded-lg text-sm"
                disabled={loading}
              >
                <option value={10}>10</option>
                <option value={20}>20</option>
                <option value={50}>50</option>
                <option value={100}>100</option>
              </select>
            </div>
          )}
          {toDelete.length > 0 && (
            <button
              onClick={() => onBulkDelete(toDelete)}
              disabled={loading}
              className={`px-4 py-2 ${SOLID_BUTTON.danger} rounded-lg flex items-center gap-2 transition disabled:opacity-50`}
            >
              <Trash2 className="w-5 h-5" />
              선택 삭제 ({toDelete.length})
            </button>
          )}
          {toRestore.length > 0 && (
            <button
              onClick={() => onBulkRestore(toRestore)}
              disabled={loading}
              className={`px-4 py-2 ${SOLID_BUTTON.confirm} rounded-lg flex items-center gap-2 transition disabled:opacity-50`}
            >
              <Undo2 className="w-5 h-5" />
              선택 복구 ({toRestore.length})
            </button>
          )}
          <button
            onClick={() => onRefresh()}
            disabled={loading}
            className="px-4 py-2 text-brand hover:bg-brand-bg rounded-lg flex items-center gap-2 transition"
          >
            <RefreshCw className={`w-5 h-5 ${loading ? 'animate-spin':''}`} />
            새로고침
          </button>
          <button
            onClick={onUpdateAllPrices}
            disabled={loading}
            className={`px-4 py-2 ${SOLID_BUTTON.confirm} rounded-lg flex items-center gap-2 transition disabled:opacity-50`}
          >
            <DollarSign className="w-5 h-5" />
            전체 가격 업데이트
          </button>
          <button
            onClick={onUpdateAllMarketCaps}
            disabled={loading}
            className={`px-4 py-2 ${SOLID_BUTTON.info} rounded-lg flex items-center gap-2 transition disabled:opacity-50`}
          >
            <TrendingUp className="w-5 h-5" />
            전체 시가총액 업데이트
          </button>
          <button
            onClick={onCollectNewSymbols}
            disabled={loading}
            title="목록을 다시 받아 DB 에 없는 종목만 추가합니다. 평일 08:00 스케줄과 같은 일입니다."
            className={`px-4 py-2 ${SOLID_BUTTON.accent} rounded-lg flex items-center gap-2 transition disabled:opacity-50`}
          >
            <PlusCircle className="w-5 h-5" />
            신규 종목 수집
          </button>
        </div>
      </div>

      <div className="overflow-x-auto">
        <table className="w-full">
          <thead className="bg-surface/50">
            <tr>
              <th className="px-4 py-3">
                <input
                  type="checkbox"
                  checked={allSelected}
                  aria-label="이 페이지 모두 고르기"
                  onChange={() => onToggleAll(currentSymbols)}
                  className="w-4 h-4 cursor-pointer"
                />
              </th>
              <SortHeader field="symbol" label="심볼" {...sortProps} />
              <th className="px-6 py-3 text-left text-xs font-medium text-tx-2 uppercase tracking-wider">
                이름
              </th>
              <SortHeader field="currentPrice" label="가격" {...sortProps} />
              <SortHeader field="marketCap" label="시가총액" {...sortProps} />
              <SortHeader field="latestDataDate" label="최신 데이터" {...sortProps} />
              <th className="px-6 py-3 text-left text-xs font-medium text-tx-2 uppercase tracking-wider">
                타입
              </th>
              {showReason && (
                <th className="px-6 py-3 text-left text-xs font-medium text-tx-2 uppercase tracking-wider">
                  사유
                </th>
              )}
              <th className="px-6 py-3 text-right text-xs font-medium text-tx-2 uppercase tracking-wider">
                작업
              </th>
            </tr>
          </thead>
          <tbody className="bg-surface divide-y divide-line">
            {assets.map((asset) => (
              <tr key={asset.symbol} className={`hover:bg-surface/50 transition ${selected.has(asset.symbol) ? 'bg-brand-bg' : ''}`}>
                <td className="px-4 py-4">
                  <input
                    type="checkbox"
                    checked={selected.has(asset.symbol)}
                    aria-label={`${asset.symbol} 고르기`}
                    onChange={() => onToggleOne(asset.symbol)}
                    className="w-4 h-4 cursor-pointer"
                  />
                </td>
                <td className="px-6 py-4 whitespace-nowrap font-semibold text-brand">
                  {asset.symbol}
                </td>
                <td className="px-6 py-4">
                  {editingSymbol === asset.symbol ? (
                    <div className="flex items-center gap-1">
                      <input
                        ref={editInput}
                        type="text"
                        aria-label={`${asset.symbol} 이름`}
                        value={editName}
                        onChange={(e) => setEditName(e.target.value)}
                        onKeyDown={(e) => {
                          // 한글 조합 중의 키는 글자를 확정하는 키
                          if (e.nativeEvent.isComposing) return;
                          if (e.key === 'Enter') saveEdit(asset.symbol);
                          if (e.key === 'Escape') cancelEdit();
                        }}
                        className="px-2 py-1 border rounded text-sm w-56"
                      />
                      <button
                        onClick={() => saveEdit(asset.symbol)}
                        disabled={loading}
                        className="p-1 text-success hover:bg-success/10 rounded disabled:opacity-50"
                        title="저장"
                      >
                        <Check className="w-4 h-4" />
                      </button>
                      <button
                        onClick={cancelEdit}
                        className="p-1 text-tx-2 hover:bg-elevated rounded"
                        title="취소"
                      >
                        <X className="w-4 h-4" />
                      </button>
                    </div>
                  ) : (
                    <div className="flex items-center gap-1 group">
                      <span>{asset.name}</span>
                      <button
                        onClick={() => startEdit(asset)}
                        disabled={loading}
                        className="p-1 text-tx-3 hover:text-brand hover:bg-brand-bg rounded transition disabled:opacity-50 [@media(hover:hover)]:opacity-0 group-hover:opacity-100 focus-visible:opacity-100"
                        title="이름 수정"
                      >
                        <Pencil className="w-3.5 h-3.5" />
                      </button>
                    </div>
                  )}
                </td>
                <td className="px-6 py-4 whitespace-nowrap">
                  <span className={asset.currentPrice == null ? 'text-tx-3' : 'font-medium'}>
                    {formatUsd(asset.currentPrice)}
                  </span>
                </td>
                <td className="px-6 py-4 whitespace-nowrap">
                  <span className={asset.marketCap == null && asset.assetType !== 'ETF' ? 'text-tx-3' : 'font-medium'}>
                    {asset.assetType === 'ETF' ? '-' : formatMarketCap(asset.marketCap)}
                  </span>
                </td>
                <td className="px-6 py-4 whitespace-nowrap">
                  <span className={asset.latestDataDate == null ? 'text-tx-3' : ''}>
                    {formatDate(asset.latestDataDate)}
                  </span>
                </td>
                <td className="px-6 py-4 whitespace-nowrap">
                  <span className="px-2 py-1 text-xs rounded-full bg-info/10 text-info">
                    {asset.assetType}
                  </span>
                </td>
                {showReason && (
                  <td className="px-6 py-4 whitespace-nowrap text-sm text-tx-2">
                    {asset.inactiveReason ? REASON_LABEL[asset.inactiveReason] : <span className="text-tx-3">-</span>}
                  </td>
                )}
                <td className="px-6 py-4 whitespace-nowrap text-right">
                  <div className="flex items-center justify-end gap-2">
                    <button
                      onClick={() => onUpdatePrice(asset.symbol)}
                      disabled={loading}
                      className="px-3 py-1 text-sm text-success hover:bg-success/10 rounded flex items-center gap-1 transition disabled:opacity-50"
                      title="가격 업데이트"
                    >
                      <DollarSign className="w-4 h-4" />
                      가격
                    </button>
                    {asset.assetType !== 'ETF' && (
                      <button
                        onClick={() => onUpdateMarketCap(asset.symbol)}
                        disabled={loading}
                        className="px-3 py-1 text-sm text-info hover:bg-info/10 rounded flex items-center gap-1 transition disabled:opacity-50"
                        title="시가총액 업데이트"
                      >
                        <TrendingUp className="w-4 h-4" />
                        시총
                      </button>
                    )}
                    {isListed(asset) ? (
                      <button
                        onClick={() => onDelete(asset.symbol)}
                        disabled={loading}
                        className="px-3 py-1 text-sm text-danger hover:bg-danger/10 rounded flex items-center gap-1 transition disabled:opacity-50"
                        title="삭제"
                      >
                        <Trash2 className="w-4 h-4" />
                        삭제
                      </button>
                    ) : (
                      <button
                        onClick={() => onRestore(asset.symbol)}
                        disabled={loading}
                        className="px-3 py-1 text-sm text-brand hover:bg-brand-bg rounded flex items-center gap-1 transition disabled:opacity-50"
                        title="상장 상태로 되돌린다"
                      >
                        <Undo2 className="w-4 h-4" />
                        복구
                      </button>
                    )}
                  </div>
                </td>
              </tr>
            ))}
          </tbody>
        </table>

        {assets.length === 0 && (
          <div className="text-center py-12 text-tx-2">
            {searchMode ? '검색 결과가 없습니다.' : '등록된 심볼이 없습니다. 신규 종목 추가를 이용하세요.'}
          </div>
        )}
      </div>

      {/* 페이지 이동(검색 모드에선 숨김) */}
      {!searchMode && totalPages > 1 && (
        <div className="mt-6 flex items-center justify-between border-t pt-4">
          <div className="text-sm text-tx-2">
            페이지 {currentPage + 1} / {totalPages}
          </div>
          <div className="flex items-center gap-2">
            <button
              onClick={() => onPageChange(0)}
              disabled={currentPage === 0 || loading}
              className="px-3 py-1 text-sm border rounded-lg hover:bg-surface/50 disabled:opacity-50 disabled:cursor-not-allowed"
            >
              처음
            </button>
            <button
              onClick={() => onPageChange(currentPage - 1)}
              aria-label="이전 페이지"
              disabled={currentPage === 0 || loading}
              className="px-3 py-1 border rounded-lg hover:bg-surface/50 disabled:opacity-50 disabled:cursor-not-allowed"
            >
              <ChevronLeft className="w-4 h-4" />
            </button>

            {pageNumbers.map((pageNum) => (
              <button
                key={pageNum}
                onClick={() => onPageChange(pageNum)}
                disabled={loading}
                className={`px-3 py-1 text-sm border rounded-lg transition ${
                  currentPage === pageNum
                    ? 'bg-brand text-brand-ink border-brand'
                    : 'hover:bg-surface/50'
                }`}
              >
                {pageNum + 1}
              </button>
            ))}

            <button
              onClick={() => onPageChange(currentPage + 1)}
              aria-label="다음 페이지"
              disabled={currentPage >= totalPages - 1 || loading}
              className="px-3 py-1 border rounded-lg hover:bg-surface/50 disabled:opacity-50 disabled:cursor-not-allowed"
            >
              <ChevronRight className="w-4 h-4" />
            </button>
            <button
              onClick={() => onPageChange(totalPages - 1)}
              disabled={currentPage >= totalPages - 1 || loading}
              className="px-3 py-1 text-sm border rounded-lg hover:bg-surface/50 disabled:opacity-50 disabled:cursor-not-allowed"
            >
              마지막
            </button>
          </div>
        </div>
      )}
    </div>
  );
}
