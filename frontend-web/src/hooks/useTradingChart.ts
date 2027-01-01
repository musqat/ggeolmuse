import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { type CandlestickChartData } from '../types/ohlc';
import { getDateRangeForTimeframe, getTodayString, subtractDays, type Timeframe } from '../utils/dateUtils';
import { ohlcCandlesQuery } from './stockQueries';

const NO_CANDLES: CandlestickChartData[] = [];

// 가까운 앞 거래일을 찾는 날 수(긴 연휴보다 넉넉히)
const CLOSEST_DAYS = 10;

interface TradingChartOptions {
  symbol: string;
  timeframe: Timeframe;
  customStartDate: string;
  customEndDate: string;
}

// 토 · 일(YYYY-MM-DD 를 UTC 자정으로 봐 시간대와 상관없음)
const isWeekend = (date: string) => [0, 6].includes(new Date(`${date}T00:00:00Z`).getUTCDay());

const closedNotice = (date: string) => `${date} 은 시세가 없는 날(휴장일)이라 고를 수 없습니다`;
const failedNotice = (date: string) => `${date} 시세를 불러오지 못했습니다. 잠시 뒤 다시 골라 주세요`;

// 거래 화면의 일봉 · 거래일 · 거래일의 봉(시세가 있는 날만 거래일로 고름)
export const useTradingChart = ({ symbol, timeframe, customStartDate, customEndDate }: TradingChartOptions) => {
  const queryClient = useQueryClient();
  const [tradeDate, setTradeDate] = useState(() => subtractDays(getTodayString(), 1));
  // 직접 고른 거래일의 봉과 그 종목(고르지 않았으면 null)
  const [picked, setPicked] = useState<{ symbol: string; candle: CandlestickChartData } | null>(null);
  const [tradeDateNotice, setTradeDateNotice] = useState<string | null>(null);

  const dateRange = useMemo(
    () => getDateRangeForTimeframe(timeframe, customStartDate, customEndDate),
    [timeframe, customStartDate, customEndDate]
  );

  const { data: chart, isLoading: loading, isLoadingError: failed, refetch } = useQuery({
    ...ohlcCandlesQuery(symbol, dateRange?.startDate ?? '', dateRange?.endDate ?? ''),
    enabled: !!symbol && !!dateRange,
  });
  const chartData = chart ?? NO_CANDLES;
  const chartLoaded = chart !== undefined;

  // 새로 받은 차트의 마지막 거래일로 거래일을 옮김(같은 종목에서 고른 날은 차트 기간이 바뀌어도 그대로)
  useEffect(() => {
    if (chartData.length === 0 || picked?.symbol === symbol) return;
    setTradeDate(chartData[chartData.length - 1].time);
    setPicked(null);
    setTradeDateNotice(null);
  }, [chartData, picked, symbol]);

  const latestOHLC = useMemo(() => {
    if (chartData.length === 0) return null;

    const { open, high, low, close } = chartData[chartData.length - 1];
    return { open, high, low, close };
  }, [chartData]);

  // 마지막으로 고른 순번
  const selectSeq = useRef(0);

  const pick = useCallback((candle: CandlestickChartData) => {
    setTradeDate(candle.time);
    setPicked({ symbol, candle });
    setTradeDateNotice(null);
  }, [symbol]);

  // 차트에 없는 봉을 받아 마지막 봉의 날로(그 사이 다시 골랐으면 버림)
  const pickOutside = useCallback(async (seq: number, start: string, date: string) => {
    let candles: CandlestickChartData[];
    try {
      candles = await queryClient.fetchQuery(ohlcCandlesQuery(symbol, start, date));
    } catch {
      if (seq === selectSeq.current) setTradeDateNotice(failedNotice(date));
      return;
    }
    if (seq !== selectSeq.current) return;
    const candle = candles.at(-1);
    if (candle) pick(candle);
    else setTradeDateNotice(closedNotice(date));
  }, [pick, queryClient, symbol]);

  // 시세가 있는 날만 거래일로(주말 · 봉 없는 날은 그대로 두고 알림, 차트 기간 밖이거나 차트를 못 받았으면 그날 봉을 따로 받음)
  const selectTradeDate = useCallback(async (date: string) => {
    const seq = ++selectSeq.current;
    if (isWeekend(date)) {
      setTradeDateNotice(closedNotice(date));
      return;
    }
    const inChart = chartData.find((d) => d.time === date);
    if (inChart) {
      pick(inChart);
      return;
    }
    const insideRange = !!dateRange && date >= dateRange.startDate && date <= dateRange.endDate;
    if (insideRange && chartLoaded) {
      setTradeDateNotice(closedNotice(date));
      return;
    }
    await pickOutside(seq, date, date);
  }, [chartData, chartLoaded, dateRange, pick, pickOutside]);

  // 그 날짜이거나 그 전 가장 가까운 거래일로(차트에 없으면 앞 열흘 봉을 따로 받음)
  const selectClosestTradeDate = useCallback(async (date: string) => {
    const seq = ++selectSeq.current;
    const inChart = chartData.filter((d) => d.time <= date).at(-1);
    if (inChart) pick(inChart);
    else await pickOutside(seq, subtractDays(date, CLOSEST_DAYS), date);
  }, [chartData, pick, pickOutside]);

  // 고른 거래일의 봉(시세가 없으면 null, 다른 날 봉으로 대신하지 않음)
  const selectedDateOHLC = useMemo(() => {
    if (!tradeDate) return null;
    const inChart = chartData.find((d) => d.time === tradeDate);
    if (inChart) return inChart;
    return picked?.symbol === symbol && picked.candle.time === tradeDate ? picked.candle : null;
  }, [tradeDate, chartData, picked, symbol]);

  return {
    chartData,
    loading,
    failed,
    reload: refetch,
    latestOHLC,
    tradeDate,
    setTradeDate,
    selectTradeDate,
    tradeDateNotice,
    selectedDateOHLC,
    selectClosestTradeDate,
  };
};
