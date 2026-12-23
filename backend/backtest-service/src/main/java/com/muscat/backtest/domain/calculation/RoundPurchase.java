package com.muscat.backtest.domain.calculation;

import com.muscat.backtest.common.enums.response.BacktestResponse;
import com.muscat.backtest.common.exception.BacktestException;
import com.muscat.commonlib.util.Amounts;
import com.muscat.commonlib.util.Decimals;
import java.math.BigDecimal;
import java.math.RoundingMode;
import org.jspecify.annotations.Nullable;

// 한 회차 매수: 체결가 · 사는 주식 수 · 수수료(USD) · 쓰는 달러(수수료 포함) · 넣는 원화
public record RoundPurchase(BigDecimal price, BigDecimal shares, BigDecimal feeUsd, BigDecimal costUsd,
                            BigDecimal amountKrw) {

  // 원화 금액만큼 삼(수수료를 뺀 달러로 소수 주, 환율이 0 이면 FX_CONVERSION_ERROR)
  public static RoundPurchase byAmount(BigDecimal amountKrw, BigDecimal marketPrice, BigDecimal fxRate,
                                       TradeCosts costs) {
    if (Decimals.isZero(fxRate)) {
      throw new BacktestException(BacktestResponse.FX_CONVERSION_ERROR);
    }
    BigDecimal costUsd = amountKrw.divide(fxRate, 8, RoundingMode.HALF_UP);
    TradeCosts.Purchase bought = costs.buyWithUsd(costUsd, marketPrice);
    return new RoundPurchase(bought.price(), bought.shares(), bought.fee(), costUsd, amountKrw);
  }

  // 정한 주식 수만큼 삼(매수 체결가 × 주식 수 + 수수료를 그 환율로 원화)
  public static RoundPurchase byShares(int shares, BigDecimal marketPrice, BigDecimal fxRate, TradeCosts costs) {
    BigDecimal count = BigDecimal.valueOf(shares);
    BigDecimal price = costs.buyPrice(marketPrice);
    BigDecimal stockUsd = price.multiply(count);
    BigDecimal fee = costs.fee(stockUsd);
    BigDecimal costUsd = stockUsd.add(fee);
    return new RoundPurchase(price, count, fee, costUsd, Amounts.convertUsdToKrw(costUsd, fxRate));
  }

  // 가진 달러로 살 수 있는 만큼(많아야 shares 주, 한 주도 못 사면 null)
  public static @Nullable RoundPurchase withinUsd(int shares, BigDecimal usd, BigDecimal marketPrice, BigDecimal fxRate,
                                                  TradeCosts costs) {
    BigDecimal perShare = costs.buyPrice(marketPrice).multiply(BigDecimal.ONE.add(costs.feeRate()));
    // 수수료가 반올림으로 내려 한 주 더 살 수 있는 경우까지
    int most = usd.divide(perShare, 0, RoundingMode.DOWN).add(BigDecimal.ONE)
      .min(BigDecimal.valueOf(shares)).intValue();
    for (int count = most; count > 0; count--) {
      RoundPurchase purchase = byShares(count, marketPrice, fxRate, costs);
      if (purchase.costUsd().compareTo(usd) <= 0) {
        return purchase;
      }
    }
    return null;
  }
}
