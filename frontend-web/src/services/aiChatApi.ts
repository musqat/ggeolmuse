import { apiClient as client } from './api/client';

// 종목 대화를 열 때 받는 숫자(모델 · 한도 없음, 구하지 못한 칸은 null, % 단위)
export interface StockCardData {
  price: number;
  change_1y: number | null;
  low_52w: number | null;
  high_52w: number | null;
  dividend_yield: number | null;
}

export interface StartConversationResponse {
  conversation_id: string;
  symbol: string;
  name: string | null;
  remaining: number;
  card: StockCardData | null;
}

export interface AskResponse {
  answer: string;
  remaining: number;
  conversation_id: string;
  symbol: string;
  // 거절 이유(off_topic · advice · prediction · other_symbol · insufficient_data, 답이면 null)
  rejected: string | null;
}

export interface QuotaResponse {
  remaining: number;
}

export interface RecommendStartResponse {
  dialog_id: string;
  // 첫 물음
  ask: string;
  remaining: number;
}

// 백테스트 추천 대화 한 번(되물음이면 ask, 조건을 다 채우면 설정 칸, 백테스트 요청 없이 끝나면 rejected)
export interface RecommendResponse {
  dialog_id: string;
  ask: string | null;
  // 백테스트 기록과 같은 모드 이름, 조건을 다 채웠을 때만
  mode: string | null;
  symbols: string[];
  start_date: string | null;
  end_date: string | null;
  // 원, 적립식 · 조건부는 한 번 살 때 금액
  amount: number | null;
  // 지금 모드로 안 되는 부분 한 줄
  note: string | null;
  // 백테스트 요청 이름 그대로의 전략 칸(이동평균 창 길이 · 손절 · 익절 · 하락률, 비율은 0.1 = 10%)
  options?: Record<string, number>;
  // 말했지만 이 모드에 칸이 없어 뺀 전략 칸(이름은 options 와 같음)
  dropped?: Record<string, number>;
  // 조건부 매수의 조건 방향(DROP 떨어질 때 · RISE 오를 때, 말에 없으면 null)
  direction?: 'DROP' | 'RISE' | null;
  rejected: string | null;
  remaining: number;
}

export const aiChatApi = {
  // 종목 확인과 대화 열기(한도 차감 없음)
  startConversation: (symbol: string) =>
    client.post<StartConversationResponse>('/chat/conversations', { symbol }),
  ask: (conversationId: string, message: string) =>
    client.post<AskResponse>('/chat', { conversation_id: conversationId, message }),
  // 오늘 남은 질문 수(한도 차감 없음)
  quota: () => client.get<QuotaResponse>('/chat/quota'),
  // 추천 대화 열기(대화 시작 수만 셈, 주식 대화에서 넘어오면 종목을 미리 채움)
  recommendStart: (symbol?: string) => client.post<RecommendStartResponse>('/chat/recommend/start', { symbol: symbol ?? null }),
  // 추천 대화에 답하기(조건을 다 채웠을 때만 하루 한도를 씀)
  recommendReply: (dialogId: string, message: string) =>
    client.post<RecommendResponse>('/chat/recommend', { dialog_id: dialogId, message }),
};
