package com.muscat.commonlib.security;

import java.util.List;

/**
 * 내부 경로 하나와 그 경로를 부를 수 있는 호출자 서비스 클라이언트(azp).
 */
public record InternalRoute(String pattern, List<String> callers) {

  public static InternalRoute of(String pattern, String... callers) {
    return new InternalRoute(pattern, List.of(callers));
  }
}
