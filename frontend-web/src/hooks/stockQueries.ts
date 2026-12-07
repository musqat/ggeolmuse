import { queryOptions } from '@tanstack/react-query';
import { stockApi } from '../services/api';
import { queryKeys, staleTimes } from '../services/queryKeys';
import { convertOHLCToCandlestick } from '../types/ohlc';

// 헤더 · 차트 · 거래 화면이 함께 쓰는 종목 코드 목록(대문자)
export const supportedSymbolsQuery = queryOptions({
  queryKey: ['stock', 'symbols'] as const,
  queryFn: async (): Promise<string[]> => {
    const response = await stockApi.getAllSymbols();
    return (Array.isArray(response.data) ? response.data : []).map((a) => String(a.symbol).toUpperCase());
  },
  staleTime: staleTimes.reference,
});

// 차트 · 거래 화면이 함께 쓰는 한 종목의 기간 일봉(캔들로 바꾼 값)
export const ohlcCandlesQuery = (symbol: string, startDate: string, endDate: string) =>
  queryOptions({
    queryKey: queryKeys.stock.ohlc(symbol, { startDate, endDate }),
    queryFn: async () => {
      const response = await stockApi.getOHLCData(symbol, startDate, endDate);
      return Array.isArray(response.data) ? convertOHLCToCandlestick(response.data) : [];
    },
    staleTime: staleTimes.chart,
  });
