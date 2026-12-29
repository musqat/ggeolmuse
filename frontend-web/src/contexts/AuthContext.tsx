import React, { useState, useEffect, useCallback } from 'react';
import { useQueryClient } from '@tanstack/react-query';
import { authApi, refreshAccessToken, type User } from '../services/api';
import { tokenManager, checkAuthStatus, endsSession, pendingLogout, saveLoginToken, TOKEN_STORAGE_KEY } from '../utils/auth';
import { buildGoogleLoginUrl, type GoogleLoginOptions } from '../utils/googleLogin';
import { AuthContext, type AuthContextType } from '../hooks/useAuth';
import { saveChatSession } from '../utils/aiChatHistory';

// 서버 세션 종료 · 쿠키 지우기(닿지 못하면 다음에 앱을 열 때 다시)
const endServerSession = async () => {
  try {
    await authApi.logout();
    pendingLogout.clear();
  } catch (error) {
    console.warn('서버 로그아웃 실패', error);
  }
};

export const AuthProvider: React.FC<{ children: React.ReactNode }> = ({ children }) => {
  const [isAuthenticated, setIsAuthenticated] = useState(false);
  const [isLoading, setIsLoading] = useState(true);
  const [user, setUser] = useState<User | null>(null);
  // 사용자별 조회 결과(계좌 · 보유 등)가 다음 사용자에게 보이지 않게 로그아웃 때 비움
  const queryClient = useQueryClient();
  // 이 기기에 남은 앞 사용자의 조회 캐시 · AI 대화
  const clearUserData = useCallback(() => {
    queryClient.clear();
    saveChatSession(null);
  }, [queryClient]);

  // 전역 로그아웃 이벤트 리스너
  useEffect(() => {
    const handleGlobalLogout = () => {
      setIsAuthenticated(false);
      setUser(null);
      tokenManager.removeTokens();
      clearUserData();
    };

    window.addEventListener('auth:logout', handleGlobalLogout);
    return () => window.removeEventListener('auth:logout', handleGlobalLogout);
  }, [clearUserData]);

  // 다른 탭의 로그아웃 · 다른 계정 로그인을 따라감(같은 사용자의 토큰 갱신은 그대로)
  useEffect(() => {
    const subOf = (token: string | null) => (token ? tokenManager.decodeToken(token)?.sub : undefined);
    const handleStorage = (event: StorageEvent) => {
      if (event.key !== TOKEN_STORAGE_KEY) return;
      const before = subOf(event.oldValue);
      if (before !== undefined && before === subOf(event.newValue)) return;
      clearUserData();
      // 다른 계정이어도 새 내 정보가 올 때까지 로그아웃 상태(고른 계좌 · AI 대화를 비움)
      setIsAuthenticated(false);
      setUser(null);
      if (event.newValue === null) return;
      authApi.getCurrentUser()
        .then((response) => {
          setUser(response.data);
          setIsAuthenticated(true);
        })
        .catch(() => undefined);
    };

    window.addEventListener('storage', handleStorage);
    return () => window.removeEventListener('storage', handleStorage);
  }, [clearUserData]);

  // 초기 인증 상태 확인
  useEffect(() => {
    const initializeAuth = async () => {
      setIsLoading(true);
      tokenManager.clearLegacyRefreshToken();
      // 구글 로그인에서 돌아온 화면이면 다음에(로그아웃 응답이 새 세션 쿠키를 지움)
      if (pendingLogout.exists() && window.location.pathname !== '/oauth/callback') await endServerSession();

      // access 가 유효하거나 refresh 쿠키로 갱신되면 로그인 유지(access 가 아예 없으면 갱신을 묻지 않음)
      // 서버가 세션을 끝냈을 때만 토큰 · AI 대화를 지움(조회 캐시는 비우면 받는 중이던 공개 시세가 로딩에 멈춤)
      try {
        if (checkAuthStatus() || (tokenManager.getToken() !== null && (await refreshAccessToken()))) {
          await refreshUserData();
          setIsAuthenticated(true);
        } else {
          tokenManager.removeTokens();
          setIsAuthenticated(false);
          setUser(null);
          saveChatSession(null);
        }
      } catch (error) {
        if (endsSession(error)) {
          tokenManager.removeTokens();
          saveChatSession(null);
        }
        setIsAuthenticated(false);
        setUser(null);
      }

      setIsLoading(false);
    };

    initializeAuth();
  }, []);

  const refreshUserData = async () => {
    const response = await authApi.getCurrentUser();
    // UserController가 직접 UserResponseDto를 리턴하므로 response.data로 접근
    setUser(response.data);
  };

  const login = async (email: string, password: string) => {
    setIsLoading(true);
    try {
      const { data } = await authApi.login({ email, password });
      // refresh token 은 서버가 httpOnly 쿠키로 심었다(이전 사용자 쿠키는 덮인다)
      saveLoginToken(data.accessToken);

      // 사용자 정보 가져오기
      await refreshUserData();

      setIsAuthenticated(true);
    } catch (error: unknown) {
      tokenManager.removeTokens();
      setIsAuthenticated(false);
      setUser(null);
      if (isAuthenticated) clearUserData();
      throw error;
    } finally {
      setIsLoading(false);
    }
  };

  // 화면은 바로 로그아웃, 서버 세션 종료 · 쿠키 지우기는 뒤에서
  const logout = () => {
    tokenManager.removeTokens();
    setIsAuthenticated(false);
    setUser(null);
    clearUserData();
    pendingLogout.add();
    void endServerSession();
  };

  const signup = async (email: string, password: string, nickname: string) => {
    setIsLoading(true);
    try {
      await authApi.register({ email, password, nickname });
      // 회원가입 후 자동 로그인하지 않음 (이메일 인증 필요)
    } finally {
      setIsLoading(false);
    }
  };

  const forgotPassword = async (email: string) => {
    setIsLoading(true);
    try {
      await authApi.forgotPassword({ email });
    } finally {
      setIsLoading(false);
    }
  };

  const resetPassword = async (token: string, newPassword: string) => {
    setIsLoading(true);
    try {
      await authApi.resetPassword({ token, newPassword });
    } finally {
      setIsLoading(false);
    }
  };

  const resendVerificationEmail = async (email: string) => {
    setIsLoading(true);
    try {
      await authApi.resendVerification({ email });
    } finally {
      setIsLoading(false);
    }
  };

  // 구글 로그인(Keycloak)으로 보내기
  const loginWithGoogle = async (options?: GoogleLoginOptions) => {
    window.location.href = await buildGoogleLoginUrl(window.location.origin, options);
  };

  const contextValue: AuthContextType = {
    isAuthenticated,
    isLoading,
    user,
    isAdmin: user?.role === 'ADMIN',
    login,
    logout,
    signup,
    refreshUserData,
    forgotPassword,
    resetPassword,
    resendVerificationEmail,
    loginWithGoogle
  };

  return <AuthContext.Provider value={contextValue}>{children}</AuthContext.Provider>;
};
