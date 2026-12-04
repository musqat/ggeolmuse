package com.muscat.gateway.config;

import org.springframework.security.oauth2.jwt.BadJwtException;

/**
 * 탈퇴 · 정지로 거부 목록에 오른 사용자의 토큰 예외(401).
 */
public class RevokedTokenException extends BadJwtException {

  // 401 응답의 WWW-Authenticate 헤더에 실리는 설명(헤더라 ASCII)
  static final String DESCRIPTION = "revoked token";

  public RevokedTokenException() {
    super(DESCRIPTION);
  }
}
