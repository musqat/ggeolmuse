package com.muscat.trade.common.util;

import com.muscat.trade.common.constants.TradeScales;
import com.muscat.trade.common.enums.type.TradeType;
import java.math.BigDecimal;
import java.math.RoundingMode;
import org.jspecify.annotations.Nullable;

// 모의 매매 체결가의 슬리피지(매수는 비싸게, 매도는 싸게)
public final class SlippagePricing {

  private SlippagePricing() {
  }

  public static BigDecimal apply(BigDecimal marketPrice, @Nullable BigDecimal slippageRate,
                                 TradeType tradeType) {
    if (slippageRate == null || slippageRate.signum() <= 0) {
      return marketPrice;
    }

    BigDecimal factor = tradeType == TradeType.BUY
      ? BigDecimal.ONE.add(slippageRate)
      : BigDecimal.ONE.subtract(slippageRate);

    return marketPrice.multiply(factor).setScale(TradeScales.EXECUTION_PRICE, RoundingMode.HALF_UP);
  }
}
