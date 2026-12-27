import type { BacktestHistoryMode, HoldingResponse, PortfolioBacktestRequest } from '../services/api';
import { settingsFromRequest } from '../components/backtest/modes/settingsFromRequest';
import { toLocalDateString, parseLocalDate, subtractMonths } from './dateUtils';

// 포트폴리오 백테스트 줄 상한
const MAX_ASSETS = 10;
// 보유 구성으로 돌릴 총액(원) · 기간(년)
const TOTAL_KRW = 10_000_000;
const YEARS = 3;

// 금액들의 비율(%)을 소수 둘째 자리로, 반올림 차이는 가장 큰 금액(첫 칸)에 더해 합 100
export const weightsSumTo100 = (amounts: number[]): number[] => {
  const sum = amounts.reduce((acc, a) => acc + a, 0);
  const weights = amounts.map((a) => Math.round((a / sum) * 10_000) / 100);
  const gap = Math.round((100 - weights.reduce((acc, w) => acc + w, 0)) * 100) / 100;
  weights[0] = Math.round((weights[0] + gap) * 100) / 100;
  return weights;
};

// 보유 종목(평가액, 없으면 투자 금액 큰 순 10개, 반올림해 0% 면 뺌)을 오늘까지 3년 동안 들고 있었다면의 포트폴리오 요청, 보유가 없으면 null
export const holdingsPortfolioRequest = (holdings: HoldingResponse[], today: string): PortfolioBacktestRequest | null => {
  const picked = holdings
    .map((holding) => ({ symbol: holding.symbol, amount: holding.currentValue || holding.totalInvestedAmount }))
    .filter((holding) => holding.amount > 0)
    .sort((a, b) => b.amount - a.amount)
    .slice(0, MAX_ASSETS);
  if (picked.length === 0) return null;

  const weights = weightsSumTo100(picked.map((holding) => holding.amount));
  const start = parseLocalDate(today);
  start.setFullYear(start.getFullYear() - YEARS);
  return {
    startDate: toLocalDateString(start),
    endDate: today,
    allocation: 'WEIGHT',
    totalAmount: TOTAL_KRW,
    method: 'LUMP_SUM',
    assets: picked
      .map((holding, index) => ({ symbol: holding.symbol, weightPercent: weights[index] }))
      .filter((asset) => asset.weightPercent > 0),
  };
};

// 새로 만든 요청을 화면 설정으로(세부 설정은 화면 기본값)
const newSettings = (type: BacktestHistoryMode, request: object) => {
  const settings = settingsFromRequest(type, JSON.stringify(request));
  return settings && { ...settings, options: undefined };
};

// 보유 구성 요청의 포트폴리오 설정
export const holdingsBacktestSettings = (request: PortfolioBacktestRequest) => newSettings('PORTFOLIO', request);

// 차트에서 고른 종목을 1년 전에 1천만 원어치 샀다면(단순 매수 설정)
export const chartBacktestSettings = (symbol: string, today: string) =>
  newSettings('SIMPLE', { symbol, startDate: subtractMonths(today, 12), endDate: today, investmentAmount: TOTAL_KRW });
