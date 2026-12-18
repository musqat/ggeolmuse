package com.muscat.backtest.common.util;

import org.jspecify.annotations.Nullable;
import org.springframework.security.oauth2.jwt.Jwt;

/** 백테스트 이력 주인(토큰의 subject) */
public final class TokenOwner {

  private TokenOwner() {
  }

  public static @Nullable String sub(@Nullable Jwt jwt) {
    if (jwt == null) {
      return null;
    }
    String sub = jwt.getSubject();
    return sub == null || sub.isBlank() ? null : sub;
  }
}
