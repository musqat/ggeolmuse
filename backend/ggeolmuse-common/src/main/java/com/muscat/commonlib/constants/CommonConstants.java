package com.muscat.commonlib.constants;

import java.math.RoundingMode;

/**
 * 공통 상수 정의
 */
public final class CommonConstants {

  // 한 페이지 최대 크기
  public static final int MAX_PAGE_SIZE = 100;

  // 금액 · 비율 계산 기본 반올림과 자릿수
  public static final RoundingMode DEFAULT_ROUNDING_MODE = RoundingMode.HALF_UP;
  public static final int DEFAULT_SCALE = 2;

  // 종목 코드(대문자 · 숫자 · 마침표 · ^ · 하이픈, 16자까지)
  public static final String SYMBOL_PATTERN = "^[A-Z0-9.^-]{1,16}$";

  private CommonConstants() {
  }
}
