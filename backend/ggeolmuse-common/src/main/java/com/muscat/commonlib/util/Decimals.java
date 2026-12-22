package com.muscat.commonlib.util;

import java.math.BigDecimal;
import org.jspecify.annotations.Nullable;

// BigDecimal 부호 확인과 비율 상수(값이 없으면 어느 부호도 아님)
public final class Decimals {

  // 비율(%) 계산의 100
  public static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

  private Decimals() {}

  public static boolean isPositive(@Nullable BigDecimal value) {
    return value != null && value.signum() > 0;
  }

  public static boolean isZero(@Nullable BigDecimal value) {
    return value != null && value.signum() == 0;
  }
}
