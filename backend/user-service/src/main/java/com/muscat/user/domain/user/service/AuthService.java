package com.muscat.user.domain.user.service;

import com.muscat.user.domain.user.dto.response.TokenResponseDto;

// 로그인 · 토큰 갱신 · 로그아웃
public interface AuthService {

  // 로그인
  TokenResponseDto login(String email, String password);

  // 토큰 갱신
  TokenResponseDto refreshToken(String refreshToken);

  // 로그아웃 (Keycloak 세션 종료)
  void logout(String refreshToken);

  // 구글 로그인 인가 코드(PKCE) → 토큰
  TokenResponseDto exchangeGoogleCode(String code, String codeVerifier, String redirectUri);
}
