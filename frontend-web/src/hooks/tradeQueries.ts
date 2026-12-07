import { queryOptions } from '@tanstack/react-query';
import { tradeApi, type TransactionHistoryItem } from '../services/api';
import { staleTimes } from '../services/queryKeys';
import { historyRefetchInterval } from '../components/trading/history/tradeHistory';

// 거래 내역 화면과 거래 화면 탭이 함께 쓰는 거래 내역(대기 매수가 있으면 짧게 다시 받음)
export const tradeHistoryQuery = queryOptions({
  queryKey: ['trade', 'history'] as const,
  queryFn: async (): Promise<TransactionHistoryItem[]> => {
    const response = await tradeApi.history();
    return response.data || [];
  },
  staleTime: staleTimes.recent,
  refetchInterval: (query) => historyRefetchInterval(query.state.data),
});
