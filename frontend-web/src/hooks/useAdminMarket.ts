import { useState } from 'react';
import { keepPreviousData, useQuery, useQueryClient } from '@tanstack/react-query';
import { marketAdminApi } from '@services/adminApi';
import type { Asset, AssetListStatus, CompanyOverview } from '@services/adminApi';
import { getApiErrorMessage } from '../utils/apiError';
import { getTodayString, subtractDays } from '../utils/dateUtils';
import { notify } from '@/components/common/notify';
import { useAdminAction } from './useAdminAction';

export const useAdminMarket = () => {
  const [searchKeyword, setSearchKeyword] = useState('');
  const [preview, setPreview] = useState<CompanyOverview | null>(null);
  const { loading: acting, error: actionError, setError, run } = useAdminAction({ notifyFailure: true });
  const queryClient = useQueryClient();

  // 페이지
  const [currentPage, setCurrentPage] = useState(0);
  const [pageSize, setPageSize] = useState(20);
  const [sortBy, setSortBy] = useState('symbol');
  const [sortDirection, setSortDirection] = useState<'asc' | 'desc'>('asc');

  // 검색한 말(검색 중이 아니면 null)
  const [searched, setSearched] = useState<string | null>(null);
  const searchActive = searched !== null;

  // 상장 · 상장폐지 · 제외 탭 중 보는 쪽
  const [listStatus, setListStatus] = useState<AssetListStatus>('LISTED');

  // 종목 요약 목록(조건이 바뀌면 그 조건으로, 받는 동안은 앞 페이지를 그대로 보임)
  const list = useQuery({
    queryKey: ['admin', 'assets', currentPage, pageSize, sortBy, sortDirection, listStatus],
    queryFn: () => marketAdminApi.getAllAssetSummaries(currentPage, pageSize, sortBy, sortDirection, listStatus),
    placeholderData: keepPreviousData,
  });
  const assets: Asset[] = list.data?.content ?? [];

  // 검색 결과(목록과 같은 앞머리 키라 작업 뒤 같이 다시 받음)
  const searchOptions = (keyword: string) => ({
    queryKey: ['admin', 'assets', 'search', keyword],
    queryFn: () => marketAdminApi.searchAssets(keyword),
  });
  const search = useQuery({ ...searchOptions(searched ?? ''), enabled: searchActive });
  const searchResults: Asset[] = search.data ?? [];

  const totalPages = list.data?.totalPages ?? 0;
  const totalElements = list.data?.totalElements ?? 0;
  // 목록이 줄어 보던 페이지가 없어지면 마지막 페이지로
  if (!list.isPlaceholderData && totalPages > 0 && currentPage >= totalPages) setCurrentPage(totalPages - 1);
  const loading = acting || list.isFetching || search.isFetching;
  const error = actionError ?? (list.isError ? '심볼 목록 조회에 실패했습니다.' : null);

  // 작업 뒤 목록 다시 받기(모든 페이지 · 조건 · 검색 결과)
  const loadAssets = () => queryClient.invalidateQueries({ queryKey: ['admin', 'assets'] });

  // 보유 종목 검색 (DB) — 등록된 종목에서 키워드 매칭
  const handleSearch = async () => {
    if (!searchKeyword.trim()) {
      clearSearch();
      return;
    }
    await run({
      call: async () => {
        await queryClient.fetchQuery({ ...searchOptions(searchKeyword), staleTime: 0 });
        setSearched(searchKeyword);
      },
      failure: () => '검색에 실패했습니다.',
    });
  };

  // 검색 해제 → 전체 목록으로 복귀
  const clearSearch = () => {
    setSearchKeyword('');
    setSearched(null);
  };

  // 외부 조회(preview) 초기화
  const resetPreview = () => setPreview(null);

  // 심볼 미리보기
  const handlePreview = async (symbol: string) => {
    await run({
      call: async () => setPreview(await marketAdminApi.previewAsset(symbol)),
      failure: () => '미리보기 조회에 실패했습니다.',
    });
  };

  // 심볼 추가(끝까지 성공하면 true)
  const handleAddAsset = async () => {
    if (!preview) return false;

    return run({
      call: async () => {
        await marketAdminApi.createAsset({
          symbol: preview.symbol,
          name: preview.name,
          country: preview.country,
          currency: preview.currency,
          assetType: preview.assetType,
          collectData: true,
          fromDate: subtractDays(getTodayString(), 365),
          toDate: getTodayString(),
          includeDividends: true,
        });

        notify.success('심볼이 추가되었고 데이터 수집이 시작되었습니다.');
        setPreview(null);
        await loadAssets();
      },
      failure: () => '심볼 추가에 실패했습니다.',
    });
  };

  // 고른 종목과 고를 때의 목록 조건
  const view = [currentPage, pageSize, sortBy, sortDirection, listStatus, searched].join('|');
  const [picked, setPicked] = useState({ view, symbols: new Set<string>() });
  const select = (symbols: Iterable<string>) => setPicked({ view, symbols: new Set(symbols) });

  // 선택 상태(지금 조건에서 골랐고 지금 목록에 있는 종목만)
  const shown = searchActive ? searchResults : assets;
  const selected = new Set(
    picked.view === view ? shown.map(a => a.symbol).filter(symbol => picked.symbols.has(symbol)) : []
  );

  const toggleOne = (symbol: string) =>
    select(selected.has(symbol) ? [...selected].filter(s => s !== symbol) : [...selected, symbol]);

  const toggleAll = (symbols: string[]) => select(selected.size === symbols.length ? [] : symbols);

  // 일괄 삭제
  const handleBulkDelete = async (symbols: string[]) => {
    if (symbols.length === 0) return;
    await run({
      confirm: { text: `${symbols.length}개 종목을 비활성화하시겠습니까?`, danger: true },
      call: async () => {
        const res = await marketAdminApi.bulkDeleteAssets(symbols);
        notify.success(res.message);
        select([]);
        await loadAssets();
      },
      failure: () => '일괄 삭제에 실패했습니다.',
    });
  };

  // 고른 종목을 한 번에 상장으로 되돌리기
  const handleBulkRestore = async (symbols: string[]) => {
    if (symbols.length === 0) return;
    await run({
      confirm: { text: `${symbols.length}개 종목을 상장 상태로 되돌리시겠습니까?` },
      call: async () => {
        const res = await marketAdminApi.bulkRestoreAssets(symbols);
        notify.success(res.message);
        select([]);
        await loadAssets();
      },
      failure: () => '일괄 복구에 실패했습니다.',
    });
  };

  // 상장폐지 종목 되돌리기(수집 대상에 다시 들어감)
  const handleRestoreAsset = async (symbol: string) => {
    await run({
      confirm: { text: `${symbol}을(를) 상장 상태로 되돌립니다. 계속할까요?` },
      call: async () => {
        await marketAdminApi.restoreAsset(symbol);
        await loadAssets();
      },
      failure: () => '심볼 복구에 실패했습니다.',
    });
  };

  // 목록 탭 바꾸기(첫 페이지)
  const handleListStatusChange = (status: AssetListStatus) => {
    setListStatus(status);
    setCurrentPage(0);
  };

  // 심볼 삭제
  const handleDeleteAsset = async (symbol: string) => {
    await run({
      confirm: { text: `${symbol}을(를) 삭제하시겠습니까?`, danger: true },
      call: async () => {
        await marketAdminApi.deleteAsset(symbol);
        notify.success('심볼이 삭제되었습니다.');
        await loadAssets();
      },
      failure: () => '심볼 삭제에 실패했습니다.',
    });
  };

  // 종목 이름 수정 (잘못 수집된 회사명 교정)
  const handleUpdateName = async (symbol: string, name: string) => {
    const trimmed = name.trim();
    if (!trimmed) {
      setError('이름은 비워둘 수 없습니다.');
      return false;
    }
    return run({
      call: async () => {
        await marketAdminApi.updateAssetName(symbol, trimmed);
        await loadAssets();
      },
      failure: (err) => getApiErrorMessage(err, '이름 수정에 실패했습니다.'),
    });
  };

  // 페이지 변경
  const handlePageChange = (newPage: number) => {
    setCurrentPage(newPage);
  };

  // 페이지 크기 변경(새 크기로 첫 페이지)
  const handlePageSizeChange = (newSize: number) => {
    setPageSize(newSize);
    setCurrentPage(0);
  };

  // 정렬 변경
  const handleSortChange = (field: string, direction: 'asc' | 'desc') => {
    setSortBy(field);
    setSortDirection(direction);
    setCurrentPage(0);
  };

  // 가격 업데이트
  const handleUpdatePrice = async (symbol: string) => {
    await run({
      confirm: { text: `${symbol}의 가격 데이터를 업데이트하시겠습니까?` },
      call: async () => {
        await marketAdminApi.updateAssetPrice(symbol);
        notify.success('가격 데이터가 업데이트되었습니다.');
        await loadAssets();
      },
      failure: (err) => getApiErrorMessage(err, '가격 업데이트에 실패했습니다.'),
    });
  };

  // 시가총액 업데이트
  const handleUpdateMarketCap = async (symbol: string) => {
    await run({
      confirm: { text: `${symbol}의 시가총액을 업데이트하시겠습니까?` },
      call: async () => {
        await marketAdminApi.updateAssetMarketCap(symbol);
        notify.success('시가총액이 업데이트되었습니다.');
        await loadAssets();
      },
      failure: (err) => getApiErrorMessage(err, '시가총액 업데이트에 실패했습니다.'),
    });
  };

  // 전체 가격 업데이트
  const handleUpdateAllPrices = async () => {
    await run({
      confirm: { text: '모든 종목의 가격 데이터를 업데이트하시겠습니까? 시간이 다소 걸릴 수 있습니다.' },
      call: async () => {
        await marketAdminApi.updateAllPrices();
        notify.success('전체 가격 데이터 업데이트가 백그라운드에서 시작되었습니다.');
      },
      failure: (err) => getApiErrorMessage(err, '전체 가격 업데이트에 실패했습니다.'),
    });
  };

  // 전체 시가총액 업데이트
  const handleUpdateAllMarketCaps = async () => {
    await run({
      confirm: { text: '모든 종목의 시가총액을 업데이트하시겠습니까? 시간이 다소 걸릴 수 있습니다.' },
      call: async () => {
        await marketAdminApi.updateAllMarketCaps();
        notify.success('전체 시가총액 업데이트가 백그라운드에서 시작되었습니다.');
      },
      failure: (err) => getApiErrorMessage(err, '전체 시가총액 업데이트에 실패했습니다.'),
    });
  };

  // 신규 상장 종목 수집
  const handleCollectNewSymbols = async () => {
    await run({
      confirm: { text: '신규 상장 종목을 지금 받아오시겠습니까? 기존 종목은 건드리지 않습니다.' },
      call: async () => {
        await marketAdminApi.collectNewSymbols();
        notify.success('신규 종목 수집이 백그라운드에서 시작되었습니다. 잠시 뒤 목록을 새로고침해 주세요.');
      },
      failure: (err) => getApiErrorMessage(err, '신규 종목 수집에 실패했습니다.'),
    });
  };


  return {
    searchKeyword,
    setSearchKeyword,
    searchResults,
    searched,
    searchActive,
    clearSearch,
    preview,
    resetPreview,
    assets,
    loading,
    error,
    actionError,
    handleSearch,
    handlePreview,
    handleAddAsset,
    handleDeleteAsset,
    handleRestoreAsset,
    listStatus,
    handleListStatusChange,
    handleUpdateName,
    handleBulkDelete,
    handleBulkRestore,
    handleUpdatePrice,
    handleUpdateMarketCap,
    handleUpdateAllPrices,
    handleUpdateAllMarketCaps,
    handleCollectNewSymbols,
    loadAssets,
    // 페이지
    currentPage,
    pageSize,
    totalPages,
    totalElements,
    sortBy,
    sortDirection,
    handlePageChange,
    handlePageSizeChange,
    handleSortChange,
    // 여러 개 고르기
    selected,
    toggleOne,
    toggleAll,
  };
};
