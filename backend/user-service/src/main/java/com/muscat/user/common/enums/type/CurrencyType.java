package com.muscat.user.common.enums.type;

import java.util.Arrays;
import java.util.Optional;

// 지원 통화 타입
public enum CurrencyType {
  KRW,   // 한국 원
  USD;   // 미국 달러

  // 문자열 코드가 이 통화인지(이름과 정확히 같을 때만)
  public boolean is(String code) {
    return name().equals(code);
  }

  // 문자열 코드의 통화(모르는 코드 · null 이면 빈 값)
  public static Optional<CurrencyType> of(String code) {
    return Arrays.stream(values()).filter(type -> type.is(code)).findFirst();
  }
}
