package com.muscat.backtest.domain.calculation;

import com.muscat.backtest.common.constants.BacktestConstants.Money;
import com.muscat.backtest.common.enums.response.BacktestResponse;
import com.muscat.backtest.common.exception.BacktestException;
import com.muscat.commonlib.util.Amounts;
import com.muscat.commonlib.util.Decimals;
import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import org.jspecify.annotations.Nullable;

// 사고팔 때 드는 비용: 수수료율과 슬리피지율(체결가를 매수는 비싸게, 매도는 싸게)
public record TradeCosts(BigDecimal feeRate, BigDecimal slippageRate) {

  public static final TradeCosts NONE = new TradeCosts(BigDecimal.ZERO, BigDecimal.ZERO);

  // 값이 싼 종목도 슬리피지가 남는 체결가 소수점 자리수
  private static final int PRICE_SCALE = 8;

  // 수수료를 센트로 반올림해 생기는 차이의 상한(USD)
  private static final BigDecimal FEE_ROUNDING_USD = new BigDecimal("0.01");

  /** 판 한 건의 체결가 · 수수료 · 수수료를 뺀 판 돈(USD) */
  public record Sale(BigDecimal price, BigDecimal fee, BigDecimal proceeds) {}

  /** 산 한 건의 체결가 · 주식 수 · 수수료(USD) */
  public record Purchase(BigDecimal price, BigDecimal shares, BigDecimal fee) {}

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

  // 산 체결가 ÷ (1 + 슬리피지율), 슬리피지율이 0 이면 체결가 그대로
  public BigDecimal boughtMarketPrice(BigDecimal price) {
    return unslipped(price, slippageRate);
  }

  // 판 체결가 ÷ (1 - 슬리피지율), 슬리피지율이 0 이면 체결가 그대로
  public BigDecimal soldMarketPrice(BigDecimal price) {
    return unslipped(price, slippageRate.negate());
  }

  // 거래 달러 × 수수료율(USD 두 자리)
  public BigDecimal fee(BigDecimal usd) {
    return usd.multiply(feeRate).setScale(Amounts.USD_SCALE, RoundingMode.HALF_UP);
  }

  // 정한 주식을 시장가의 매도 체결가에 판 한 건
  public Sale sell(BigDecimal shares, BigDecimal marketPrice) {
    BigDecimal price = sellPrice(marketPrice);
    BigDecimal gross = shares.multiply(price).setScale(8, RoundingMode.HALF_UP);
    BigDecimal fee = fee(gross);
    return new Sale(price, fee, gross.subtract(fee));
  }

  // 수수료를 뺀 달러로 시장가의 매수 체결가에 소수 주를 산 한 건(시장가가 0 이면 SHARES_CALCULATION_ERROR)
  public Purchase buyWithUsd(BigDecimal usd, BigDecimal marketPrice) {
    if (Decimals.isZero(marketPrice)) {
      throw new BacktestException(BacktestResponse.SHARES_CALCULATION_ERROR);
    }
    BigDecimal price = buyPrice(marketPrice);
    BigDecimal fee = fee(usd);
    return new Purchase(price, usd.subtract(fee).divide(price, Money.SHARES_SCALE, RoundingMode.HALF_UP), fee);
  }

  // 판 돈이 정한 달러 이상이 되는 주식 수: (달러 + 수수료 반올림 차이) ÷ 한 주를 팔아 남는 달러를 소수 여덟째에서 올림, 보유보다 많으면 보유 전부
  public BigDecimal sharesToSell(BigDecimal usd, BigDecimal marketPrice, BigDecimal held) {
    return usd.add(feeRounding()).divide(netPrice(marketPrice), Money.SHARES_SCALE, RoundingMode.CEILING).min(held);
  }

  // 한 주를 팔아 남는 달러(매도 체결가에서 수수료율만큼 뺌, 수수료 반올림 전)
  public BigDecimal netPrice(BigDecimal marketPrice) {
    return sellPrice(marketPrice).multiply(BigDecimal.ONE.subtract(feeRate));
  }

  // 수수료를 센트로 반올림해 생기는 차이의 상한(USD, 수수료율이 0 이면 0)
  public BigDecimal feeRounding() {
    return feeRate.signum() > 0 ? FEE_ROUNDING_USD : BigDecimal.ZERO;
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

  private static BigDecimal unslipped(BigDecimal price, BigDecimal rate) {
    return rate.signum() == 0 ? price : price.divide(BigDecimal.ONE.add(rate), MathContext.DECIMAL64);
  }

  private static BigDecimal orZero(@Nullable BigDecimal rate) {
    return rate != null ? rate : BigDecimal.ZERO;
  }
}
