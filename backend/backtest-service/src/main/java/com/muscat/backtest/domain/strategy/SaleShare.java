package com.muscat.backtest.domain.strategy;

import com.muscat.backtest.common.constants.BacktestConstants.Money;
import java.math.BigDecimal;
import java.math.RoundingMode;
import org.jspecify.annotations.Nullable;

// 매도 규칙이 정한 팔 주식 수 · 전량인지 · 거래 이유
record SaleShare(BigDecimal shares, boolean all, String trigger) {

  // 보유 × 팔 비율(소수 여덟째 반올림, 1 이상이면 전량), 반올림해 0 주면 null
  static @Nullable SaleShare of(BigDecimal held, BigDecimal rate, String trigger) {
    BigDecimal shares = rate.compareTo(BigDecimal.ONE) >= 0
      ? held
      : held.multiply(rate).setScale(Money.SHARES_SCALE, RoundingMode.HALF_UP);
    return shares.signum() == 0 ? null : portion(held, shares, trigger);
  }

  // 같은 주식 수를 지금 보유 기준으로(전량이었거나 지금 보유보다 많으면 지금 보유 전부)
  SaleShare rebased(BigDecimal held) {
    return portion(held, all ? held : shares, trigger);
  }

  private static SaleShare portion(BigDecimal held, BigDecimal shares, String trigger) {
    boolean all = shares.compareTo(held) >= 0;
    return new SaleShare(all ? held : shares, all, trigger);
  }
}
