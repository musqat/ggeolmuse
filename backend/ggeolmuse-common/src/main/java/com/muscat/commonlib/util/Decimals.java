package com.muscat.commonlib.util;

import java.math.BigDecimal;

// BigDecimal 부호 확인(값이 없으면 어느 부호도 아님)
public final class Decimals {

  private Decimals() {}

  public static boolean isPositive(BigDecimal value) {
    return value != null && value.signum() > 0;
  }

  public static boolean isZero(BigDecimal value) {
    return value != null && value.signum() == 0;
  }
}
