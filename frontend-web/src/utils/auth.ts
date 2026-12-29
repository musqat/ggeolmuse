// JWT 토큰 관리 유틸리티
import { isAxiosError } from 'axios';
import { saveChatSession } from './aiChatHistory';

export interface JwtPayload {
  exp?: number;
  sub?: string;
  email?: string;
  auth_time?: number; // 로그인한 시각(초, 토큰을 갱신해도 그대로)
  [claim: string]: unknown;
}

export const TOKEN_STORAGE_KEY = 'accessToken';
// 남은 refresh token 값을 지울 때만 쓰는 옛 키
export const REFRESH_TOKEN_STORAGE_KEY = 'refreshToken';

// 서버에 아직 닿지 않은 로그아웃
const PENDING_LOGOUT_KEY = 'pendingLogout';

export const pendingLogout = {
  exists: (): boolean => localStorage.getItem(PENDING_LOGOUT_KEY) !== null,
  add: (): void => localStorage.setItem(PENDING_LOGOUT_KEY, '1'),
  clear: (): void => localStorage.removeItem(PENDING_LOGOUT_KEY),
};

// 토큰 저장/조회/삭제
export const tokenManager = {
  getToken: (): string | null => {
    return localStorage.getItem(TOKEN_STORAGE_KEY);
  },

  setToken: (token: string): void => {
    localStorage.setItem(TOKEN_STORAGE_KEY, token);
  },

  removeToken: (): void => {
    localStorage.removeItem(TOKEN_STORAGE_KEY);
  },

  // access token 과 남은 옛 refresh token 지우기
  removeTokens: (): void => {
    localStorage.removeItem(TOKEN_STORAGE_KEY);
    localStorage.removeItem(REFRESH_TOKEN_STORAGE_KEY);
  },

  // 예전 버전이 localStorage 에 둔 refresh token 만 지운다(로그인은 유지)
  clearLegacyRefreshToken: (): void => {
    localStorage.removeItem(REFRESH_TOKEN_STORAGE_KEY);
  },

  // JWT payload(base64url · UTF-8)
  decodeToken: (token: string): JwtPayload | null => {
    try {
      const payload = token.split('.')[1];
      if (!payload) return null;

      const base64 = payload.replace(/-/g, '+').replace(/_/g, '/');
      const binary = atob(base64.padEnd(Math.ceil(base64.length / 4) * 4, '='));
      const bytes = Uint8Array.from(binary, (char) => char.charCodeAt(0));
      return JSON.parse(new TextDecoder().decode(bytes));
    } catch {
      // 토큰 형식이 아니면 payload 를 못 읽음
      return null;
    }
  },

  // 토큰 만료 확인
  isTokenExpired: (token: string): boolean => {
    const payload = tokenManager.decodeToken(token);
    if (!payload || !payload.exp) return true;

    const now = Math.floor(Date.now() / 1000);
    return payload.exp < now;
  },

  // 현재 저장된 토큰이 유효한지 확인
  isCurrentTokenValid: (): boolean => {
    const token = tokenManager.getToken();
    if (!token) return false;

    return !tokenManager.isTokenExpired(token);
  },
};

// 새로 로그인한 토큰 저장(앞서 이 기기를 쓰던 사용자와 다르면 남은 AI 대화를 지움)
export const saveLoginToken = (accessToken: string): void => {
  const before = tokenManager.getToken();
  const beforeUser = before ? tokenManager.decodeToken(before)?.sub : undefined;
  if (beforeUser !== tokenManager.decodeToken(accessToken)?.sub) saveChatSession(null);
  tokenManager.setToken(accessToken);
  // 남은 로그아웃을 나중에 보내면 새 세션이 끝남
  pendingLogout.clear();
};

// 인증 상태 확인
export const checkAuthStatus = (): boolean => {
  return tokenManager.isCurrentTokenValid();
};

// 서버가 세션을 끝냈다고 답한 오류(400 · 401 · 403)
export const endsSession = (error: unknown): boolean => {
  const status = isAxiosError(error) ? error.response?.status : undefined;
  return status === 400 || status === 401 || status === 403;
};
