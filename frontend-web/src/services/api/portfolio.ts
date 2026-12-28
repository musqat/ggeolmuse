import { apiClient } from './client';

// 보유 종목 정보
export type HoldingResponse = {
  id: number;
  accountId: number;
  symbol: string;
  totalQuantity: number;              // 총 보유 수량
  avgPurchasePrice: number;           // 평균 매수 단가
  totalInvestedAmount: number;        // 총 투자 금액
  createdAt: string;
  currentPrice?: number;              // 현재가
  currentValue?: number;              // 현재 평가액
  unrealizedPnL?: number;             // 미실현 손익
  returnRate?: number;                // 수익률
  totalDividends?: number;            // 들고 있는 주식이 받은 세후 배당
  splitRatio?: number | null;         // 보유에 반영한 분할 비율 누적(분할 뒤 주식 수 ÷ 처음 주식 수)
};

// 포트폴리오 요약 정보
export type PortfolioSummaryResponse = {
  totalInvestedAmount: number;        // 총 투자 금액
  totalCurrentValue: number;          // 총 현재 평가액
  totalUnrealizedPnL: number;         // 총 미실현 손익
  totalReturnRate: number;            // 총 수익률
  holdingCount: number;               // 보유 종목 수
  holdings: HoldingResponse[];
  symbolReturnRates: { [symbol: string]: number };      // 종목별 수익률
  symbolUnrealizedPnL: { [symbol: string]: number };    // 종목별 미실현 손익
  unpricedSymbols?: string[];         // 현재가가 없어 평가 · 손익 · 수익률에서 뺀 종목
};

// 수익 흐름 기간(1M 은 30일 · 3M 은 90일 · 1Y 는 365일 전부터, ALL 은 첫 거래일부터)
export type ProfitFlowPeriod = '1M' | '3M' | '1Y' | 'ALL';

// 거래일 하나의 원화 수익(평가손익 + 실현 손익 + 받은 배당 − 수수료)과 같은 거래일에 들고 있던 종목 매수 금액(투자 원금)
export type ProfitPoint = { date: string; profitKrw: number; investedKrw: number };

// 기간 안 수익 흐름과 최고 · 최저 · 현재 수익(점이 없으면 best · worst 는 null)
export type ProfitFlowResponse = {
  points: ProfitPoint[];
  best: ProfitPoint | null;
  worst: ProfitPoint | null;
  currentProfitKrw: number;
  risk?: AccountRisk | null;            // 점이 30개보다 적으면 null
};

// 추가 매수를 뺀 달러 시간가중 수익 지수의 수익률 · 낙폭 · 변동성 · 샤프(백테스트와 같은 정의, %)
export type AccountRisk = {
  timeWeightedReturnPercent: number;
  mdd: number;
  mddPeakDate: string | null;
  mddTroughDate: string | null;
  mddRecoveryDate: string | null;     // 아직 회복 전이면 null
  volatility: number | null;
  sharpe: number | null;              // 변동성이 0 이면 null
};

// 달 하나(YYYY-MM)의 원화 수익 변화(그 달 마지막 점 − 앞 달 마지막 점)
export type MonthlyProfit = { month: string; profitKrw: number };

// 매도 하나의 실현 손익(판 날 환율이 없으면 fxRate null · 원화 0)
export type ProfitSale = {
  tradeId: number;
  accountId: number;
  date: string;
  symbol: string;
  quantity: number;
  priceUsd: number;
  realizedUsd: number;
  fxRate: number | null;
  realizedKrw: number;
  returnPercent: number;
};

// 기간 끝에 들고 있는 종목 하나의 평가 손익(종가를 못 받으면 closeUsd · closeDate null)
export type ProfitHolding = {
  symbol: string;
  quantity: number;
  averagePriceUsd: number;
  closeUsd: number | null;
  closeDate: string | null;
  unrealizedUsd: number;
  unrealizedKrw: number;
  returnPercent: number;
};

// 수익 탭 자세히(달마다 수익 · 판 거래 · 들고 있는 종목, 맨 위 원화는 줄 값의 합)
export type ProfitDetailResponse = {
  monthly: MonthlyProfit[];
  realizedKrw: number;
  unrealizedKrw: number;
  sales: ProfitSale[];
  holdings: ProfitHolding[];
};

// 종목 하나의 기간 기여(칸마다 기간 끝 값 − 기간 시작 전 값, 원화, 수수료는 뺀 금액을 양수로)
export type SymbolContribution = {
  symbol: string;
  realizedKrw: number;
  unrealizedKrw: number;
  dividendKrw: number;
  feeKrw: number;
  totalKrw: number;
  sharePercent: number;
  held: boolean;
};

// 종목별 기여(합 큰 것부터, totalKrw 는 종목 합)
export type SymbolContributionResponse = {
  totalKrw: number;
  symbols: SymbolContribution[];
};

// 배당락일 달 하나(YYYY-MM)의 세후 배당 합
export type MonthlyDividend = { month: string; netUsd: number; netKrw: number };

// 종목 하나의 기간 세후 배당 합(sharePercent 는 전체 세후 원화 대비)
export type SymbolDividend = {
  symbol: string;
  netUsd: number;
  netKrw: number;
  payoutCount: number;
  sharePercent: number;
};

// 계좌 · 종목 · 배당락일 하나의 배당(배당락일 환율이 없으면 fxRate null · 원화 0)
export type DividendPayout = {
  exDate: string;
  accountId: number;
  symbol: string;
  shares: number;
  dividendPerShareUsd: number;
  grossUsd: number;
  taxUsd: number;
  netUsd: number;
  fxRate: number | null;
  netKrw: number;
};

// 배당락일이 기간 안인 배당(달은 오래된 달부터, 종목은 세후 원화 큰 것부터, 내역은 최근부터, 맨 위 합은 줄 값의 합)
export type DividendStatsResponse = {
  netKrw: number;
  netUsd: number;
  grossUsd: number;
  taxUsd: number;
  payoutCount: number;
  monthly: MonthlyDividend[];
  symbols: SymbolDividend[];
  payouts: DividendPayout[];
};

export type FxDirection = 'KRW_TO_USD' | 'USD_TO_KRW';

// 환전 한 건(원화→달러는 낸 원화 · 받은 달러, 달러→원화는 받은 원화 · 판 달러, 효과는 기간 끝 환율 기준)
export type FxExchange = {
  date: string;
  accountId: number;
  direction: FxDirection;
  krwAmount: number;
  usdAmount: number;
  rate: number;
  marketRate: number | null;            // 그 날짜 이하 가장 늦은 시장 환율
  effectKrw: number;
};

// 환전한 원금의 환율 효과(기간 끝 환율이 없으면 currentRate null, 환전 달러 합이 0 이하면 averageRate null)
export type FxStatsResponse = {
  fxEffectKrw: number;
  currentRate: number | null;
  averageRate: number | null;
  heldUsd: number;
  krwToUsdKrw: number;
  usdToKrwUsd: number;
  exchangeCount: number;
  exchanges: FxExchange[];
};

export type Weekday = 'MONDAY' | 'TUESDAY' | 'WEDNESDAY' | 'THURSDAY' | 'FRIDAY' | 'SATURDAY' | 'SUNDAY';

// 거래일 요일 하나의 체결 수
export type WeekdayTrades = { weekday: Weekday; count: number };

// 종목 하나의 체결 수와 체결 금액(수량 × 체결가 합, 수수료 제외)
export type SymbolTrades = {
  symbol: string;
  tradeCount: number;
  buyCount: number;
  sellCount: number;
  amountUsd: number;
};

// 기간 안 거래일의 완료 체결 패턴(들고 있던 수량을 판 매도가 없으면 averageHoldingDays null, 매도가 없으면 winRatePercent null, 요일은 월요일부터 7개)
export type TradingHabitsResponse = {
  buyCount: number;
  sellCount: number;
  tradingDays: number;
  averageHoldingDays: number | null;
  winCount: number;
  lossCount: number;
  winRatePercent: number | null;
  weekdays: WeekdayTrades[];
  topSymbols: SymbolTrades[];
  nonClosePrices: PriceTypeTrades[];     // 시가 · 고가 · 저가 · 직접 입력 순 4개
  unrecordedPriceCount: number;         // 가격 유형이 남지 않은 옛 체결 수
};

export type NonClosePriceType = 'OPEN' | 'HIGH' | 'LOW' | 'MANUAL';

// 종가 아닌 가격 유형 하나의 체결 수
export type PriceTypeTrades = { priceType: NonClosePriceType; count: number };

// 거래일 하나의 SPY 원화 수익
export type MarketPoint = { date: string; profitKrw: number };

// 같은 날짜에 같은 돈을 SPY 에 넣었을 때의 수익 흐름(수익 흐름 점과 같은 날짜, SPY 종가나 점 날짜 환율이 없으면 빈 points · 0)
export type MarketComparisonResponse = {
  symbol: string;
  points: MarketPoint[];
  currentProfitKrw: number;
};

export const portfolioApi = {
  // 전체 포트폴리오 조회
  getPortfolio: () =>
    apiClient.get<HoldingResponse[]>('/portfolio'),

  // 계좌별 포트폴리오 조회
  getAccountPortfolio: (accountId: number) =>
    apiClient.get<HoldingResponse[]>(`/portfolio/account/${accountId}`),

  // 포트폴리오 종합 정보 조회 (현재가 필요)
  getPortfolioSummary: () =>
    apiClient.get<PortfolioSummaryResponse>('/portfolio/summary'),

  // 계좌 하나 또는 전체 계좌의 기간 수익 흐름
  getProfitFlow: (accountId: number | 'all', period: ProfitFlowPeriod) =>
    apiClient.get<ProfitFlowResponse>('/portfolio/stats/flow', { params: { accountId, period } }),

  // 계좌 하나 또는 전체 계좌의 기간 수익 탭 자세히
  getProfitDetail: (accountId: number | 'all', period: ProfitFlowPeriod) =>
    apiClient.get<ProfitDetailResponse>('/portfolio/stats/profit', { params: { accountId, period } }),

  // 계좌 하나 또는 전체 계좌의 기간 종목별 기여
  getSymbolContributions: (accountId: number | 'all', period: ProfitFlowPeriod) =>
    apiClient.get<SymbolContributionResponse>('/portfolio/stats/symbols', { params: { accountId, period } }),

  // 계좌 하나 또는 전체 계좌의 기간 배당
  getDividendStats: (accountId: number | 'all', period: ProfitFlowPeriod) =>
    apiClient.get<DividendStatsResponse>('/portfolio/stats/dividends', { params: { accountId, period } }),

  // 계좌 하나 또는 전체 계좌의 기간 환율 효과
  getFxStats: (accountId: number | 'all', period: ProfitFlowPeriod) =>
    apiClient.get<FxStatsResponse>('/portfolio/stats/fx', { params: { accountId, period } }),

  // 계좌 하나 또는 전체 계좌의 기간 거래 패턴
  getTradingHabits: (accountId: number | 'all', period: ProfitFlowPeriod) =>
    apiClient.get<TradingHabitsResponse>('/portfolio/stats/habits', { params: { accountId, period } }),

  // 계좌 하나 또는 전체 계좌의 기간 S&P 500(SPY) 비교
  getMarketComparison: (accountId: number | 'all', period: ProfitFlowPeriod) =>
    apiClient.get<MarketComparisonResponse>('/portfolio/stats/market', { params: { accountId, period } }),
};
