import { apiClient as client } from './api/client';

export interface StartConversationResponse {
  conversation_id: string;
  symbol: string;
  name: string | null;
  remaining: number;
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

// 백테스트 추천(모드는 백테스트 기록과 같은 이름, 거절이면 mode null · rejected 안내)
export interface RecommendResponse {
  mode: string | null;
  symbols: string[];
  start_date: string | null;
  end_date: string | null;
  // 원, 적립식 · 조건부는 한 번 살 때 금액
  amount: number | null;
  // 지금 모드로 안 되는 부분 한 줄
  note: string | null;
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
  // 요청에서 백테스트 설정 뽑기(질문과 같은 하루 한도)
  recommend: (message: string) => client.post<RecommendResponse>('/chat/recommend', { message }),
};
