package com.muscat.backtest.domain.calculation;

import java.math.BigDecimal;
import java.math.RoundingMode;
import org.jspecify.annotations.Nullable;

// 사고팔 때 드는 비용: 수수료율과 슬리피지율(체결가를 매수는 비싸게, 매도는 싸게)
public record TradeCosts(BigDecimal feeRate, BigDecimal slippageRate) {

  public static final TradeCosts NONE = new TradeCosts(BigDecimal.ZERO, BigDecimal.ZERO);

  // 값이 싼 종목도 슬리피지가 남는 체결가 소수점 자리수
  private static final int PRICE_SCALE = 8;

  // 비운 칸은 0
  public static TradeCosts of(@Nullable BigDecimal feeRate, @Nullable BigDecimal slippageRate) {
    return new TradeCosts(orZero(feeRate), orZero(slippageRate));
  }

  // 시장가 × (1 + 슬리피지율), 슬리피지율이 0 이면 시장가 그대로
  public BigDecimal buyPrice(BigDecimal marketPrice) {
    return slipped(marketPrice, slippageRate);
  }

  // 시장가 × (1 - 슬리피지율), 슬리피지율이 0 이면 시장가 그대로
  public BigDecimal sellPrice(BigDecimal marketPrice) {
    return slipped(marketPrice, slippageRate.negate());
  }

  // 거래 달러 × 수수료율(USD 두 자리)
  public BigDecimal fee(BigDecimal usd) {
    return BacktestCalculations.calculateTradingFee(usd, feeRate);
  }

  // 시장가 평가 1달러를 팔아 남는 달러(슬리피지 · 매도 수수료를 뺀 비율)
  public BigDecimal keptOnSale() {
    return BigDecimal.ONE.subtract(slippageRate).multiply(BigDecimal.ONE.subtract(feeRate));
  }

  private static BigDecimal slipped(BigDecimal marketPrice, BigDecimal rate) {
    return rate.signum() == 0
      ? marketPrice
      : marketPrice.multiply(BigDecimal.ONE.add(rate)).setScale(PRICE_SCALE, RoundingMode.HALF_UP);
  }

  private static BigDecimal orZero(@Nullable BigDecimal rate) {
    return rate != null ? rate : BigDecimal.ZERO;
  }
}
