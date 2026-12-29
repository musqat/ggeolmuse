import React, { useState, useEffect, useId, useRef } from 'react';
import ReactDOM from 'react-dom';
import { X, Send, Maximize2, Minimize2 } from 'lucide-react';
import { aiChatApi } from '../../services/aiChatApi';
import { useAuth } from '../../hooks/useAuth';
import { useAiChat } from '../../hooks/useAiChat';
import { loadChatSession, saveChatSession, type ChatSession } from '../../utils/aiChatHistory';
import { tokenManager } from '../../utils/auth';
import { getApiErrorCode, getApiErrorMessage, getApiErrorStatus } from '../../utils/apiError';
import { LAYER } from '@/styles/layers';
import { useModalDialog } from '../common/useModalDialog';
import type { SettingsSnapshot } from '../backtest/settings/snapshot';
import { useRecommendDialog } from './useRecommendDialog';
import StockCard from './StockCard';

interface AiChatModalProps {
  onRequireLogin: () => void;
  // 추천 설정으로 백테스트 화면 열기
  onRunSettings?: (settings: SettingsSnapshot) => void;
}

const SYMBOL_PLACEHOLDER = '종목 코드를 입력해주세요 (예: AAPL)';
const QUESTION_PLACEHOLDER = '예: RSI 어때? · 1년 추이는? · 배당은?';
const RECOMMEND_PLACEHOLDER = '예: 애플을 5년 동안 매달 100만 원씩 샀다면?';
// 입력 길이 제한(서버와 같게 종목 코드 16자 · 질문 500자)
const USED_UP_PLACEHOLDER = '오늘 횟수를 다 썼습니다';
const SYMBOL_MAX_LENGTH = 16;
const QUESTION_MAX_LENGTH = 500;

// **굵게**만 <strong>으로 렌더, 나머지는 평문
function renderWithBold(text: string): React.ReactNode[] {
  return text.split(/(\*\*.+?\*\*)/g).map((part, i) =>
    part.startsWith('**') && part.endsWith('**') ? (
      <strong key={i}>{part.slice(2, -2)}</strong>
    ) : (
      <React.Fragment key={i}>{part}</React.Fragment>
    )
  );
}

// 오류 문구(이유 코드가 있으면 서버 문구, 없으면 상태 코드로)
function errorText(e: unknown): string {
  if (getApiErrorCode(e)) return getApiErrorMessage(e, '요청에 실패했습니다.');
  const status = getApiErrorStatus(e);
  if (status === 429) return '요청이 많습니다. 잠시 뒤 다시 시도해 주세요.';
  if (status === 404 || status === 503) return 'AI 분석 기능은 현재 환경에서 사용할 수 없습니다.';
  return '분석 요청에 실패했습니다. 잠시 후 다시 시도해주세요.';
}

const AiChatModal: React.FC<AiChatModalProps> = ({ onRequireLogin, onRunSettings }) => {
  const { isAuthenticated, isLoading: authLoading } = useAuth();
  const { isOpen, autoSymbol, closeChat, consumeAutoSymbol } = useAiChat();
  const [session, setSession] = useState<ChatSession | null>(() => loadChatSession());
  const [input, setInput] = useState('');
  // 기다리는 요청(start 는 종목 확인, ask 는 답)
  const [pending, setPending] = useState<'start' | 'ask' | null>(null);
  // 답을 기다리는 동안 차트에서 고른 종목(답 뒤 바꾸기 버튼으로, 새 대화 · 다음 질문이면 거둠)
  const [nextSymbol, setNextSymbol] = useState<string | null>(null);
  const [remaining, setRemaining] = useState<number | null>(null);
  const [error, setError] = useState('');
  const [expanded, setExpanded] = useState(false);
  // 처음 버튼에서 주식 검색을 골랐는지(대화가 있으면 이미 고른 것)
  const [stockChosen, setStockChosen] = useState(() => session !== null);
  // 처음 버튼에서 백테스트 추천을 골랐는지(추천 기록은 저장하지 않아 새로고침하면 사라짐)
  const [recommendChosen, setRecommendChosen] = useState(false);
  const recommend = useRecommendDialog({ onRemaining: setRemaining, onError: (e) => setError(errorText(e)) });
  const resetRecommend = recommend.reset;
  const bodyRef = useRef<HTMLDivElement>(null);
  const inputRef = useRef<HTMLInputElement>(null);
  const rootRef = useRef<HTMLDivElement>(null);
  const panelRef = useRef<HTMLDivElement>(null);
  const toastHostRef = useRef<HTMLDivElement>(null);
  const titleId = useId();
  const loading = pending !== null || recommend.pending;
  useModalDialog({ open: isOpen, onClose: closeChat, rootRef, panelRef, toastHostRef });

  // 대화 변경 시 localStorage 저장
  useEffect(() => {
    saveChatSession(session);
  }, [session]);

  // 로그인이 풀리면 대화 지우기(같은 브라우저의 다음 사용자가 못 보게, 확인 중에는 기다림)
  // 토큰이 남은 로그아웃은 서버 오류라 저장된 대화를 두고, 다시 로그인되면 저장된 것으로 맞춤
  const signedOut = useRef(false);
  useEffect(() => {
    if (!authLoading && isAuthenticated && signedOut.current) {
      signedOut.current = false;
      setSession(loadChatSession());
    }
    if (!authLoading && !isAuthenticated) {
      signedOut.current = true;
      if (tokenManager.getToken() === null) setSession(null);
      setStockChosen(false);
      setRecommendChosen(false);
      resetRecommend();
      setRemaining(null);
      setError('');
    }
  }, [authLoading, isAuthenticated, resetRecommend]);

  // 남은 횟수를 모르거나 0회면 열 때 묻기(실패하면 다음 응답까지 숨김)
  useEffect(() => {
    if (!isOpen || !isAuthenticated || (remaining ?? 0) > 0) return;
    let stale = false;
    aiChatApi
      .quota()
      .then((res) => {
        if (!stale) setRemaining(res.data.remaining);
      })
      .catch(() => {});
    return () => {
      stale = true;
    };
  }, [isOpen, isAuthenticated, remaining]);

  // 주식 검색 · 백테스트 추천을 고르면 입력 칸으로
  useEffect(() => {
    if (stockChosen || recommendChosen) inputRef.current?.focus();
  }, [stockChosen, recommendChosen]);

  // 새 메시지 시 맨 아래로 스크롤
  useEffect(() => {
    bodyRef.current?.scrollTo({ top: bodyRef.current.scrollHeight });
  }, [session, pending, nextSymbol, recommend.turns, recommend.pending]);

  // 종목 확인과 대화 열기(한도 차감 없음)
  // 대화 중 다른 종목으로 바꾸다 실패하면 지금 대화를 두고 오류 앞에 그 종목 표시
  const start = async (rawSymbol: string) => {
    const symbol = rawSymbol.trim();
    if (!symbol || loading) return;
    const switching = session !== null;
    setError('');
    setNextSymbol(null);
    setPending('start');
    try {
      const res = await aiChatApi.startConversation(symbol);
      setSession({
        conversationId: res.data.conversation_id,
        symbol: res.data.symbol,
        name: res.data.name,
        card: res.data.card,
        turns: [],
        updatedAt: Date.now(),
      });
      setRemaining(res.data.remaining);
    } catch (e: unknown) {
      setError(switching ? `${symbol.toUpperCase()}: ${errorText(e)}` : errorText(e));
    } finally {
      setPending(null);
    }
  };

  const ask = async (message: string) => {
    const msg = message.trim();
    if (!msg || loading || !session) return;
    const current = session;
    setError('');
    setNextSymbol(null);
    setSession({ ...current, turns: [...current.turns, { role: 'user', text: msg }] });
    setPending('ask');
    try {
      const res = await aiChatApi.ask(current.conversationId, msg);
      // 기다리는 동안 대화가 지워졌거나(로그아웃) 대화 ID 가 다르면 답을 버림
      setSession((s) =>
        s && s.conversationId === current.conversationId
          ? { ...s, turns: [...s.turns, { role: 'ai', text: res.data.answer }], updatedAt: Date.now() }
          : s
      );
      setRemaining(res.data.remaining);
    } catch (e: unknown) {
      if (getApiErrorCode(e) === 'CONVERSATION_NOT_FOUND') setSession(null);
      else if (loadChatSession()?.conversationId === current.conversationId) {
        // 답을 못 받은 질문은 대화에서 빼고 입력 칸으로 되돌림(그 사이 대화가 바뀌거나 지워졌으면 버림)
        setSession(current);
        setInput(msg);
      }
      setError(errorText(e));
    } finally {
      setPending(null);
    }
  };

  // 종목을 지정해 열면 그 종목으로 대화 시작(질문은 안 보냄)
  // 추천 화면은 닫고, 추천 답을 기다리는 중이면 그 뒤에 시작
  // 답을 기다리는 중이면 바로 바꾸지 않고 답 뒤 바꾸기 버튼으로
  useEffect(() => {
    if (!isOpen || !autoSymbol || !isAuthenticated) return;
    setRecommendChosen(false);
    resetRecommend();
    if (pending === 'start' || recommend.pending) return;
    const symbol = autoSymbol.trim().toUpperCase();
    consumeAutoSymbol();
    if (session?.symbol === symbol) return;
    if (pending === 'ask') setNextSymbol(symbol);
    else start(symbol);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [isOpen, autoSymbol, isAuthenticated, pending, recommend.pending]);

  if (!isOpen) return null;

  // 추천을 고르면 종목 대화가 있어도 추천 화면(처음으로를 누르면 종목 대화로)
  const recommending = recommendChosen;
  // 종목 질문을 오늘 다 썼는지(추천 · 종목 고르기는 그대로)
  const usedUp = !recommending && session !== null && remaining === 0;
  const showInput = session !== null || stockChosen || recommending;

  const handleSend = () => {
    if (loading) return;
    const text = input;
    setInput('');
    if (recommending) void recommend.send(text).then((kept) => kept || setInput(text));
    else if (session) ask(text);
    else start(text);
  };

  const chooseRecommend = (symbol?: string) => {
    setRecommendChosen(true);
    setError('');
    recommend.open(symbol);
  };

  const backToChoice = () => {
    setRecommendChosen(false);
    recommend.reset();
    setError('');
  };

  const changeSymbol = () => {
    setSession(null);
    setError('');
  };

  return ReactDOM.createPortal(
    <div
      ref={rootRef}
      style={{ position: 'fixed', inset: 0, zIndex: LAYER.modal, display: 'flex', alignItems: 'flex-end', justifyContent: 'flex-end', padding: '24px' }}
    >
      <div aria-hidden="true" className="absolute inset-0 bg-black/50" onClick={closeChat} />
      <div
        ref={panelRef}
        role="dialog"
        aria-modal="true"
        aria-labelledby={titleId}
        tabIndex={-1}
        className={`relative bg-surface rounded-2xl shadow-xl w-full flex flex-col focus:outline-none ${expanded ? 'max-w-2xl' : 'max-w-md'}`}
        style={{ height: expanded ? '88vh' : '70vh' }}
      >
        {/* 헤더 */}
        <div className="flex items-center justify-between p-4 border-b border-line">
          <h2 id={titleId} className="font-bold text-tx-1">AI 대화</h2>
          <div className="flex items-center gap-1">
            <button
              onClick={() => setExpanded((v) => !v)}
              title={expanded ? '작게 보기' : '크게 보기'}
              className="text-tx-3 hover:text-tx-1 p-1"
            >
              {expanded ? <Minimize2 className="w-4 h-4" /> : <Maximize2 className="w-4 h-4" />}
            </button>
            <button onClick={closeChat} aria-label="닫기" data-dialog-close className="text-tx-3 hover:text-tx-1 p-1">
              <X className="w-5 h-5" />
            </button>
          </div>
        </div>

        {/* 백테스트 추천 중 */}
        {isAuthenticated && recommending && (
          <div className="flex items-center justify-between px-4 py-2 border-b border-line text-sm">
            <span className="font-semibold text-tx-1">백테스트 추천</span>
            <button onClick={backToChoice} disabled={loading} className="text-xs text-tx-3 hover:text-tx-1 disabled:opacity-50">
              처음으로
            </button>
          </div>
        )}

        {/* 대화 중인 종목 */}
        {isAuthenticated && session && !recommending && (
          <div className="flex items-center justify-between px-4 py-2 border-b border-line text-sm">
            <span className="font-semibold text-tx-1">
              {session.symbol}
              {session.name ? ` · ${session.name}` : ''}
            </span>
            <button
              onClick={changeSymbol}
              disabled={loading}
              className="text-xs text-tx-3 hover:text-tx-1 disabled:opacity-50"
            >
              종목 바꾸기
            </button>
          </div>
        )}

        {/* 본문(더해진 답 · 진행 · 오류를 화면 읽기 프로그램이 읽음) */}
        <div ref={bodyRef} role="log" aria-live="polite" aria-label="대화 내용" className="flex-1 overflow-y-auto p-4 space-y-3">
          {isAuthenticated && session?.card && !recommending && (
            <StockCard card={session.card} onStrategy={() => chooseRecommend(session.symbol)} />
          )}
          {!isAuthenticated ? (
            <div className="text-center py-10">
              <p className="text-tx-2 mb-4">로그인하면 AI 대화를 써 볼 수 있어요.</p>
              <button
                onClick={onRequireLogin}
                className="bg-brand text-brand-ink px-4 py-2 rounded-lg hover:bg-brand-dark"
              >
                로그인하기
              </button>
            </div>
          ) : !showInput ? (
            <div className="py-6 text-center">
              <p className="text-tx-1 mb-4">무엇을 해 볼까요?</p>
              <div className="flex justify-center gap-2">
                <button
                  onClick={() => setStockChosen(true)}
                  data-autofocus
                  className="bg-brand text-brand-ink px-4 py-2 rounded-lg hover:bg-brand-dark"
                >
                  주식 검색
                </button>
                <button
                  onClick={() => chooseRecommend()}
                  className="px-4 py-2 border border-line-strong text-tx-1 rounded-lg hover:bg-elevated"
                >
                  백테스트 추천
                </button>
              </div>
            </div>
          ) : recommending ? (
            <>
              <ul className="text-xs text-tx-3 leading-relaxed list-disc pl-4 space-y-1">
                <li>빠진 방식 · 종목은 되물어 채우고, 조건을 다 채우면 하루 한도를 씁니다</li>
                <li>말하지 않은 기간 · 금액은 백테스트 화면 기본값으로 채웁니다</li>
                <li>채운 설정은 백테스트 화면에서 고쳐 직접 실행합니다</li>
              </ul>
              {recommend.turns.map((turn, i) =>
                turn.role === 'user' ? (
                  <div key={i} className="text-sm whitespace-pre-wrap p-3 rounded-lg bg-brand-bg text-tx-1 ml-8">
                    {turn.text}
                  </div>
                ) : (
                  <div key={i} className="text-sm p-3 rounded-lg bg-elevated text-tx-1 mr-8 space-y-1">
                    {turn.text && <p>{turn.text}</p>}
                    {turn.lines?.map((line) => (
                      <p key={line}>{line}</p>
                    ))}
                    {turn.note && <p className="text-tx-2">{turn.note}</p>}
                    {turn.settings && onRunSettings && (
                      <button
                        onClick={() => turn.settings && onRunSettings(turn.settings)}
                        className="mt-2 bg-brand text-brand-ink px-3 py-1.5 rounded-lg hover:bg-brand-dark"
                      >
                        이 설정으로 돌려 보기
                      </button>
                    )}
                  </div>
                ),
              )}
            </>
          ) : !session || session.turns.length === 0 ? (
            <div className="text-xs text-tx-3 leading-relaxed">
              {!session && <p className="text-sm text-tx-1 mb-2">어떤 주식이 궁금하세요?</p>}
              <p className="mb-2">
                {session
                  ? `${session.symbol}의 지표 · 추이 · 배당, 회사 이야기, 금리 · 환율 같은 시장 이야기를 물어보세요.`
                  : '종목을 정하면 그 종목 이야기와 금리 · 환율 같은 시장 이야기를 물어볼 수 있습니다.'}
              </p>
              <ul className="list-disc pl-4 space-y-1">
                <li>한 번에 한 종목만 다룹니다 (예: AAPL)</li>
                <li>사도 되는지 · 앞으로의 주가는 답하지 않습니다</li>
                <li>투자 자문/권유가 아닙니다</li>
                <li>실적·뉴스는 반영하지 않습니다</li>
                <li>과거 데이터 기반이며 미래 수익을 보장하지 않습니다</li>
                <li>대화 기록은 이어 묻기를 위해 서버에 5시간, 이 브라우저에 최근 대화만 남습니다 (영구 저장 아님)</li>
              </ul>
            </div>
          ) : (
            session.turns.map((t, i) => (
              <div
                key={i}
                className={`text-sm whitespace-pre-wrap p-3 rounded-lg ${
                  t.role === 'user' ? 'bg-brand-bg text-tx-1 ml-8' : 'bg-elevated text-tx-1 mr-8'
                }`}
              >
                {t.role === 'ai' ? renderWithBold(t.text) : t.text}
              </div>
            ))
          )}
          {loading && (
            <div className="text-sm text-tx-3">
              {recommend.pending ? '설정 만드는 중...' : pending === 'start' ? '종목 확인 중...' : '분석 중...'}
            </div>
          )}
          {session && nextSymbol && (
            <button
              onClick={() => start(nextSymbol)}
              disabled={loading}
              className="text-sm px-3 py-1.5 border border-line-strong text-tx-1 rounded-lg hover:bg-elevated disabled:opacity-50"
            >
              {nextSymbol} 대화로 바꾸기
            </button>
          )}
          {error && <div className="text-sm text-danger">{error}</div>}
        </div>

        {/* 입력 */}
        {isAuthenticated && showInput && (
          <div className="p-3 border-t border-line">
            {remaining !== null && (
              <div className="text-xs text-tx-3 mb-2">오늘 남은 횟수: {remaining}회</div>
            )}
            {recommending && <div className="text-xs text-tx-3 mb-2">요청은 기능 개선에 쓰여요</div>}
            <div className="flex gap-2">
              <input
                ref={inputRef}
                aria-label={recommending ? '추천 요청' : session ? '질문' : '종목 코드'}
                value={input}
                onChange={(e) => setInput(e.target.value)}
                // 한글을 조합하는 Enter 는 글자 확정으로 두고 보내지 않음
                onKeyDown={(e) => e.key === 'Enter' && !e.nativeEvent.isComposing && handleSend()}
                data-autofocus
                placeholder={recommending ? RECOMMEND_PLACEHOLDER : usedUp ? USED_UP_PLACEHOLDER : session ? QUESTION_PLACEHOLDER : SYMBOL_PLACEHOLDER}
                maxLength={session || recommending ? QUESTION_MAX_LENGTH : SYMBOL_MAX_LENGTH}
                className="flex-1 px-3 py-2 border border-line-strong rounded-lg focus:outline-none focus:ring-2 focus:ring-brand"
                // 받는 동안 disabled 면 포커스를 잃음
                readOnly={loading}
                disabled={usedUp}
              />
              <button
                onClick={handleSend}
                disabled={loading || usedUp}
                aria-label="보내기"
                className="bg-brand text-brand-ink px-3 rounded-lg hover:bg-brand-dark disabled:opacity-50"
              >
                <Send className="w-4 h-4" />
              </button>
            </div>
          </div>
        )}
        <div ref={toastHostRef} />
      </div>
    </div>,
    document.body
  );
};

export default AiChatModal;
