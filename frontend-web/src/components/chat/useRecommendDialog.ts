import { useCallback, useRef, useState } from 'react';
import { aiChatApi, type RecommendResponse } from '../../services/aiChatApi';
import { getApiErrorCode } from '../../utils/apiError';
import type { SettingsSnapshot } from '../backtest/settings/snapshot';
import { describeRecommendation, settingsFromRecommendation } from './recommendSettings';

// 추천 대화 한 줄(사용자 말 · AI 되물음 · 조건을 다 채운 설정)
export interface RecommendTurn {
  role: 'user' | 'ai';
  text?: string;
  lines?: string[];
  note?: string | null;
  settings?: SettingsSnapshot | null;
}

interface Options {
  onRemaining: (remaining: number) => void;
  onError: (error: unknown) => void;
}

// 백테스트 추천 대화(서버가 빠진 모드 · 종목을 되묻고, 조건을 다 채우거나 거절로 끝나면 다음 말은 새 대화)
export function useRecommendDialog({ onRemaining, onError }: Options) {
  const [turns, setTurns] = useState<RecommendTurn[]>([]);
  const [pending, setPending] = useState(false);
  // 이어 갈 대화(끝났으면 null)
  const dialogId = useRef<string | null>(null);

  const begin = async (symbol?: string): Promise<string> => {
    const { data } = await aiChatApi.recommendStart(symbol);
    dialogId.current = data.dialog_id;
    onRemaining(data.remaining);
    return data.ask;
  };

  // 처음으로 돌아간 횟수(답을 기다리는 사이 바뀌었는지)
  const rounds = useRef(0);

  const open = async (symbol?: string) => {
    setTurns([]);
    setPending(true);
    try {
      const ask = await begin(symbol);
      setTurns([{ role: 'ai', text: ask }]);
    } catch (e: unknown) {
      onError(e);
    } finally {
      setPending(false);
    }
  };

  const answerOf = (data: RecommendResponse): RecommendTurn => {
    if (data.ask) return { role: 'ai', text: data.ask };
    dialogId.current = null;
    if (data.rejected) return { role: 'ai', text: data.rejected };
    return { role: 'ai', lines: describeRecommendation(data), note: data.note, settings: settingsFromRecommendation(data) };
  };

  // 끝난 대화면 새로 열고, 서버가 대화가 없다고 하면 새로 열어 한 번 다시 보냄
  const reply = async (message: string): Promise<RecommendResponse> => {
    if (!dialogId.current) await begin();
    try {
      return (await aiChatApi.recommendReply(dialogId.current as string, message)).data;
    } catch (e: unknown) {
      if (getApiErrorCode(e) !== 'DIALOG_NOT_FOUND') throw e;
      await begin();
      return (await aiChatApi.recommendReply(dialogId.current as string, message)).data;
    }
  };

  // 요청을 보내 답을 대화에 더함(실패하면 요청을 대화에서 빼고 false, 그 사이 처음으로 돌아갔으면 true)
  const send = async (text: string): Promise<boolean> => {
    const message = text.trim();
    if (!message || pending) return true;
    const before = turns;
    const round = rounds.current;
    setTurns((current) => [...current, { role: 'user', text: message }]);
    setPending(true);
    try {
      const data = await reply(message);
      setTurns((current) => [...current, answerOf(data)]);
      onRemaining(data.remaining);
      return true;
    } catch (e: unknown) {
      onError(e);
      if (rounds.current !== round) return true;
      setTurns(before);
      return false;
    } finally {
      setPending(false);
    }
  };

  const reset = useCallback(() => {
    rounds.current += 1;
    dialogId.current = null;
    setTurns([]);
  }, []);

  return { turns, pending, open, send, reset };
}
