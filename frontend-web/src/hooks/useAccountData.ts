import { useQuery, useQueryClient } from '@tanstack/react-query';
import {
  accountsApi,
  portfolioApi,
  type AccountSummary,
  type AccountBalance,
  type AccountCash,
  type PortfolioSummaryResponse
} from '../services/api';
import { accountListQuery } from './useAccounts';
import { staleTimes } from '@services/queryKeys';

interface UseAccountDataReturn {
  accounts: AccountSummary[];
  accountBalances: Map<number, AccountCash>;
  portfolioSummary: PortfolioSummaryResponse | null;
  currentExchangeRate: number;
  // 현재 환율을 못 받아 서버의 고정 대체 환율로 셌는지
  exchangeRateFallback: boolean;
  // 계좌는 있는데 현재 환율 요청이 실패해 원화 합계를 못 내는지
  rateUnavailable: boolean;
  // 계좌마다 원화 + 달러 × 환율(원화)
  cashKrw: number;
  // 현금 + 주식 평가액(원화)
  totalAssets: number;
  // 주식 평가액(포트폴리오 요약)을 못 받아 총자산이 현금만인지
  stocksUnavailable: boolean;
  // 현재가가 없어 총자산에서 빠진 종목('all' 은 모든 계좌)
  unpricedOf: (accountId: number | 'all') => string[];
  // 계좌 하나의 현금 + 그 계좌 보유 평가액(원화)
  assetsOf: (accountId: number) => number;
  loading: boolean;
  error: string | null;
  refetch: () => Promise<void>;
}

// 계좌마다 원화 + 달러 × 환율(환율이 없으면 0)
const calculateCash = (accountBalances: Map<number, AccountCash>, exchangeRate: number): number => {
  if (!exchangeRate) return 0;

  let cash = 0;
  accountBalances.forEach((balance) => {
    cash += balance.balanceKrw + balance.balanceUsd * exchangeRate;
  });
  return cash;
};

// 현금 + 목록에 있는 계좌의 주식 평가액(달러) × 환율(환율이 없으면 0)
const calculateTotalAssets = (
  accountBalances: Map<number, AccountCash>,
  portfolioSummary: PortfolioSummaryResponse | null,
  exchangeRate: number
): number => {
  if (!exchangeRate) return 0;

  const stocks = (portfolioSummary?.holdings ?? [])
    .filter((holding) => accountBalances.has(Number(holding.accountId)))
    .reduce((sum, holding) => sum + (holding.currentValue ?? 0), 0);
  return calculateCash(accountBalances, exchangeRate) + stocks * exchangeRate;
};

// 계좌 하나의 원화 + 달러 × 환율 + 그 계좌 보유 평가액(달러) × 환율(환율 · 잔액이 없으면 0)
const calculateAccountAssets = (
  accountId: number,
  accountBalances: Map<number, AccountCash>,
  portfolioSummary: PortfolioSummaryResponse | null,
  exchangeRate: number
): number => {
  const balance = accountBalances.get(accountId);
  if (!exchangeRate || !balance) return 0;

  const stocks = (portfolioSummary?.holdings ?? [])
    .filter((holding) => Number(holding.accountId) === accountId)
    .reduce((sum, holding) => sum + (holding.currentValue ?? 0), 0);
  return balance.balanceKrw + (balance.balanceUsd + stocks) * exchangeRate;
};

// 목록에 있는 계좌의 평가액 없는 보유 종목(겹치면 한 번)
const findUnpriced = (
  accountId: number | 'all',
  accountBalances: Map<number, AccountCash>,
  portfolioSummary: PortfolioSummaryResponse | null
): string[] => {
  const symbols = (portfolioSummary?.holdings ?? [])
    .filter((holding) => holding.currentValue == null)
    .filter((holding) => accountBalances.has(Number(holding.accountId)))
    .filter((holding) => accountId === 'all' || Number(holding.accountId) === accountId)
    .map((holding) => holding.symbol);
  return [...new Set(symbols)];
};

// 로그인했을 때 계좌 목록(잔액 포함) · 현재 환율 · 포트폴리오 요약을 불러옴
export const useAccountData = (isAuthenticated: boolean): UseAccountDataReturn => {
  const queryClient = useQueryClient();

  // 계좌 목록 · 환율 · 포트폴리오를 한 번에 조회
  const {
    data,
    isLoading: loading,
    error: queryError,
    refetch
  } = useQuery({
    queryKey: ['account', 'data'],
    queryFn: async () => {
      // 계좌 목록(진행 중인 같은 요청이 있으면 같이 씀)
      const accountList = await queryClient.fetchQuery({ ...accountListQuery, staleTime: 0 });

      const balanceMap = new Map<number, AccountCash>(accountList.map(account =>
        [account.accountId, { balanceKrw: account.krwBalance, balanceUsd: account.usdBalance }]
      ));

      // 원화 환산 환율은 첫 계좌 잔액 응답의 현재 환율(실패해도 계속)
      let rateSource: AccountBalance | null = null;
      if (accountList.length > 0) {
        try {
          rateSource = (await accountsApi.getAccountBalance(accountList[0].accountId)).data;
        } catch (err) {
          console.warn('환율 조회 실패:', err);
        }
      }

      // 서버가 받은 현재가로 계산한 포트폴리오 요약(총자산 계산용, 실패해도 계속)
      let portfolioSummary: PortfolioSummaryResponse | null = null;
      try {
        portfolioSummary = (await portfolioApi.getPortfolioSummary()).data;
      } catch (err) {
        // 포트폴리오는 선택적이므로 에러가 나도 계속 진행
        console.warn('포트폴리오 조회 실패:', err);
      }

      return {
        accounts: accountList,
        accountBalances: balanceMap,
        portfolioSummary,
        stocksUnavailable: portfolioSummary === null,
        currentExchangeRate: rateSource?.currentExchangeRate ?? 0,
        exchangeRateFallback: rateSource?.exchangeRateFallback ?? false
      };
    },
    enabled: isAuthenticated,
    staleTime: staleTimes.balance,
  });

  const accountBalances = data?.accountBalances || new Map<number, AccountCash>();
  const portfolioSummary = data?.portfolioSummary || null;
  const currentExchangeRate = data?.currentExchangeRate || 0;

  return {
    accounts: data?.accounts || [],
    accountBalances,
    portfolioSummary,
    currentExchangeRate,
    exchangeRateFallback: data?.exchangeRateFallback ?? false,
    rateUnavailable: !!data && data.accounts.length > 0 && !currentExchangeRate,
    cashKrw: calculateCash(accountBalances, currentExchangeRate),
    totalAssets: calculateTotalAssets(accountBalances, portfolioSummary, currentExchangeRate),
    stocksUnavailable: data?.stocksUnavailable ?? false,
    unpricedOf: (accountId) => findUnpriced(accountId, accountBalances, portfolioSummary),
    assetsOf: (accountId) => calculateAccountAssets(accountId, accountBalances, portfolioSummary, currentExchangeRate),
    loading,
    error: queryError ? '계좌 정보를 불러오는데 실패했습니다.' : null,
    refetch: async () => { await refetch(); }
  };
};
