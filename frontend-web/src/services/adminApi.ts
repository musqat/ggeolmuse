import { apiClient as api } from './api/client';

// ==================== Market Admin APIs ====================

export interface Asset {
  symbol: string;
  name: string;
  country: string;
  currency: string;
  assetType: string;
  marketCap?: number;
  active?: boolean;
  delistedDate?: string;
  currentPrice?: number;
  latestDataDate?: string;
  // 비활성 이유(활성이면 없음)
  inactiveReason?: InactiveReason | null;
}

export type InactiveReason = 'DELISTED' | 'NO_CANDLES' | 'ADMIN_DELETED' | 'NAME_RULE' | 'LOW_VOLUME';

interface BulkDeleteResponse {
  requested: number;
  deleted: number;
  message: string;
}

interface BulkRestoreResponse {
  requested: number;
  restored: number;
  message: string;
}

// 관리자 종목 목록의 탭(상장 · 상장폐지 · 폐지일 없이 내린 제외)
export type AssetListStatus = 'LISTED' | 'DELISTED' | 'EXCLUDED';

export interface PageResponse<T> {
  content: T[];
  totalPages: number;
  totalElements: number;
  size: number;
  number: number;
}

// 신규 종목 미리보기(공급원에서 받은 종목 한 건)
export interface CompanyOverview {
  symbol: string;
  name: string;
  country: string;
  currency: string;
  assetType: string;
  marketCap?: number;
}

interface CreateAssetRequest {
  symbol: string;
  name?: string;
  country?: string;
  currency?: string;
  assetType?: string;
  collectData: boolean;
  fromDate: string;
  toDate: string;
  includeDividends: boolean;
}

export const marketAdminApi = {
  searchAssets: async (keyword: string): Promise<Asset[]> => {
    const { data } = await api.get<Asset[]>('/admin/market/assets/search', {
      params: { keyword },
    });
    return data;
  },

  previewAsset: async (symbol: string): Promise<CompanyOverview> => {
    const { data } = await api.get<CompanyOverview>(`/admin/market/assets/preview/${symbol}`);
    return data;
  },


  getAllAssetSummaries: async (
    page = 0,
    size = 20,
    sortBy = 'symbol',
    direction = 'asc',
    status: AssetListStatus = 'LISTED'
  ): Promise<PageResponse<Asset>> => {
    const { data } = await api.get<PageResponse<Asset>>('/admin/market/assets/summary', {
      params: { page, size, sortBy, direction, status },
    });
    return data;
  },

  createAsset: async (request: CreateAssetRequest): Promise<void> => {
    await api.post('/admin/market/assets', request);
  },

  updateAssetName: async (symbol: string, name: string): Promise<void> => {
    await api.put(`/admin/market/assets/${symbol}`, { name });
  },

  deleteAsset: async (symbol: string): Promise<void> => {
    await api.delete(`/admin/market/assets/${symbol}`);
  },

  restoreAsset: async (symbol: string): Promise<void> => {
    await api.post(`/admin/market/assets/${symbol}/restore`);
  },

  bulkDeleteAssets: async (symbols: string[]): Promise<BulkDeleteResponse> => {
    const { data } = await api.post<BulkDeleteResponse>(
      '/admin/market/assets/bulk-delete',
      { symbols }
    );
    return data;
  },

  bulkRestoreAssets: async (symbols: string[]): Promise<BulkRestoreResponse> => {
    const { data } = await api.post<BulkRestoreResponse>(
      '/admin/market/assets/bulk-restore',
      { symbols }
    );
    return data;
  },

  updateAssetPrice: async (symbol: string): Promise<void> => {
    await api.post(`/admin/market/assets/${symbol}/update-price`);
  },

  updateAssetMarketCap: async (symbol: string): Promise<void> => {
    await api.post(`/admin/market/assets/${symbol}/update-market-cap`);
  },

  updateAllPrices: async (): Promise<void> => {
    await api.post('/admin/market/update/candles');
  },

  updateAllMarketCaps: async (): Promise<void> => {
    await api.post('/admin/market/update/market-cap');
  },

  // 탐색 시작만(3천만 행 집계라 몇 분 걸려 게이트웨이 30초 제한을 넘음)
  startUnadjustedScan: async (from: string): Promise<UnadjustedResponse> => {
    const { data } = await api.post<UnadjustedResponse>(
      '/admin/market/candles/unadjusted/scan',
      null,
      { params: { from } }
    );
    return data;
  },

  // 마지막 탐색 결과(running 이 true 면 도는 중)
  findUnadjustedSymbols: async (): Promise<UnadjustedResponse> => {
    const { data } = await api.get<UnadjustedResponse>('/admin/market/candles/unadjusted');
    return data;
  },

  // 일봉이 20일 넘게 빈 종목 탐색 시작만(전 종목 일봉을 훑어 게이트웨이 30초 제한을 넘음)
  startCandleGapScan: async (from: string): Promise<UnadjustedResponse> => {
    const { data } = await api.post<UnadjustedResponse>('/admin/market/candles/gaps/scan', null, { params: { from } });
    return data;
  },

  // 마지막 빈 구간 탐색 결과(running 이 true 면 도는 중)
  findCandleGaps: async (): Promise<UnadjustedResponse> => {
    const { data } = await api.get<UnadjustedResponse>('/admin/market/candles/gaps');
    return data;
  },

  // 지정 종목만 다시 받기(수집은 백그라운드)
  refreshCandles: async (symbols: string[], from: string): Promise<RefreshResponse> => {
    const { data } = await api.post<RefreshResponse>("/admin/market/candles/refresh", {
      symbols,
      from,
    });
    return data;
  },

  // 활성 종목 전체를 1970-01-01 부터 다시 받기(요청은 바로 돌아오고 수집은 백그라운드)
  refreshAllCandles: async (): Promise<RefreshAllResponse> => {
    const { data } = await api.post<RefreshAllResponse>('/admin/market/candles/refresh-all');
    return data;
  },

  // 마지막 전체 다시 받기 기록(한 번도 안 했으면 lastRunAt null)
  findLastRefreshAll: async (): Promise<RefreshAllResponse> => {
    const { data } = await api.get<RefreshAllResponse>('/admin/market/candles/refresh-all');
    return data;
  },

  // 신규 상장 종목 지금 받기(평일 08:00 스케줄과 같은 일, 없는 심볼만 추가)
  collectNewSymbols: async (): Promise<void> => {
    await api.post('/admin/market/update/symbols');
  },

  // 환율 빈 날과 진행 중이거나 마지막 수집
  findFxCollect: async (): Promise<FxCollectResponse> => {
    const { data } = await api.get<FxCollectResponse>('/admin/market/fx/collect');
    return data;
  },

  // 환율 빠진 날 채우기(missing) · 전체 다시 받기(all) 시작(수집은 백그라운드)
  startFxCollect: async (mode: 'missing' | 'all'): Promise<FxCollectResponse> => {
    const { data } = await api.post<FxCollectResponse>('/admin/market/fx/collect', null, { params: { mode } });
    return data;
  },
};

export interface UnadjustedResponse {
  running: boolean;
  from: string | null;
  count: number;
  symbols: string[] | null;
  finishedAt: string | null;
  tookMillis: number;
  error: string | null;
}

export interface RefreshResponse {
  requested: number;
  published: number;
  notFound: string[];
  from: string;
  to: string;
}

// lastRunAt 은 KST 시각
export interface RefreshAllResponse {
  lastRunAt: string | null;
  published: number;
}

// startedAt · finishedAt 은 KST 시각, mode 는 서버를 다시 띄운 뒤 null
export interface FxCollectResponse {
  missingCount: number;
  // 최근 빈 날(최근부터 최대 열 개)
  missingDates: string[] | null;
  running: boolean;
  mode: 'MISSING' | 'ALL' | null;
  startedAt: string | null;
  finishedAt: string | null;
  total: number;
  processed: number;
  filled: number;
  failed: number;
  lastDate: string | null;
  stoppedReason: string | null;
}

// ==================== User Admin APIs ====================

export interface UserSummary {
  userId: number;
  email: string;
  username: string | null;  // 구글 가입 때 이름이 겹치면 null
  role: 'USER' | 'ADMIN';
  enabled: boolean;
  emailVerified: boolean;
  createdAt: string;
  lastLoginAt: string | null;
}

export interface UserStats {
  totalUsers: number;
  activeUsers: number;
  inactiveUsers: number;
  adminUsers: number;
}

interface AccountSummary {
  accountId: number;
  accountName: string;
  balanceKrw: number;
  balanceUsd: number;
  createdAt: string;
}

export interface UserDetail {
  userId: number;
  email: string;
  username: string | null;  // 구글 가입 때 이름이 겹치면 null
  role: 'USER' | 'ADMIN';
  enabled: boolean;
  emailVerified: boolean;
  createdAt: string;
  updatedAt: string;
  lastLoginAt: string | null;
  accounts: AccountSummary[];
}

// 계좌 하나의 넣은 배당 · 받을 몫 합과 그 차이(받을 몫 − 넣은 배당), 다른 배당락일 수
export interface PayoutDiff {
  userId: string;
  accountId: number;
  settled: number;
  target: number;
  delta: number;
  differingRows: number;
}

export const tradeAdminApi = {
  // 배당 몫 전체 재계산(체결 · 몫 · 넣은 배당이 있는 계좌 · 종목마다 다시 계산 요청, 요청한 자리 수)
  reconcileDividends: async (): Promise<{ requested: number }> => {
    const { data } = await api.post<{ requested: number }>('/admin/trade/dividends/reconcile');
    return data;
  },

  // 넣은 배당과 받을 몫이 다른 계좌(모두 맞으면 빈 목록)
  getPayoutDiff: async (): Promise<PayoutDiff[]> => {
    const { data } = await api.get<PayoutDiff[]>('/admin/trade/dividends/payout-diff');
    return data;
  },

  // 최근 days 일(최대 90) 완료 체결 수와 많이 거래한 종목
  getStats: async (days = 90): Promise<TradeStats> => {
    const { data } = await api.get<TradeStats>('/admin/trade/stats', { params: { days } });
    return data;
  },
};

export const userAdminApi = {
  getUsers: async (page = 0, size = 20, sort = 'createdAt,desc'): Promise<PageResponse<UserSummary>> => {
    const { data } = await api.get<PageResponse<UserSummary>>('/admin/users', {
      params: { page, size, sort },
    });
    return data;
  },

  getUserDetail: async (userId: number): Promise<UserDetail> => {
    const { data } = await api.get<UserDetail>(`/admin/users/${userId}`);
    return data;
  },

  getUserStats: async (): Promise<UserStats> => {
    const { data } = await api.get<UserStats>('/admin/users/stats');
    return data;
  },

  updateUserRole: async (userId: number, role: 'USER' | 'ADMIN'): Promise<void> => {
    await api.patch(`/admin/users/${userId}/role`, { role });
  },

  updateUserEnabled: async (userId: number, enabled: boolean): Promise<void> => {
    await api.patch(`/admin/users/${userId}/enabled`, { enabled });
  },

  // 강제 닉네임 변경
  updateNickname: async (userId: number, nickname: string): Promise<UserSummary> => {
    const { data } = await api.patch<UserSummary>(`/admin/users/${userId}/nickname`, { nickname });
    return data;
  },

  // 강제 비밀번호 변경
  updatePassword: async (userId: number, newPassword: string): Promise<void> => {
    await api.patch(`/admin/users/${userId}/password`, { newPassword });
  },

  // 이메일 강제 인증
  verifyEmail: async (userId: number): Promise<UserSummary> => {
    const { data } = await api.patch<UserSummary>(`/admin/users/${userId}/verify-email`);
    return data;
  },

  // 강제 탈퇴
  deleteUser: async (userId: number): Promise<void> => {
    await api.delete(`/admin/users/${userId}`);
  },
};


// 순위 한 줄(종목 코드 · 모드 · 분류와 그 수)
export interface RankedCount {
  key: string;
  count: number;
}

// AI 대화 통계(label 은 서버가 붙인 화면 이름)
export interface ChatStats {
  days: number;
  conversations: number;
  recommendations: number;
  beyond_requests: number;
  symbols: (RankedCount & { label: string })[];
  modes: (RankedCount & { label: string })[];
  beyond: (RankedCount & { label: string })[];
}

export interface BacktestStats {
  days: number;
  runs: number;
  symbols: RankedCount[];
  modes: RankedCount[];
  modeSymbols: { mode: string; symbol: string; count: number }[];
}

export interface TradeStats {
  days: number;
  trades: number;
  symbols: RankedCount[];
}

export const chatAdminApi = {
  // 최근 days 일(최대 90) 물어본 종목 · 추천 전략 · 없는 전략 분류
  getStats: async (days = 90): Promise<ChatStats> => {
    const { data } = await api.get<ChatStats>('/admin/chat/stats', { params: { days } });
    return data;
  },
};

export const backtestAdminApi = {
  // 최근 days 일(최대 90) 로그인 실행의 종목 · 모드 순위
  getStats: async (days = 90): Promise<BacktestStats> => {
    const { data } = await api.get<BacktestStats>('/admin/backtest/stats', { params: { days } });
    return data;
  },
};
