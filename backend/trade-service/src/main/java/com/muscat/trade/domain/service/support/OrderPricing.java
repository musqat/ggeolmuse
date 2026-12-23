package com.muscat.trade.domain.service.support;

import com.muscat.commonlib.util.Amounts;
import com.muscat.trade.common.enums.type.PriceType;
import com.muscat.trade.common.enums.type.TradeType;
import com.muscat.trade.common.util.SlippagePricing;
import com.muscat.trade.domain.dto.account.AccountBalanceDto;
import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * 주문 한 건의 체결가와 수수료율(주문과 거래 가능 수량이 같은 식으로 계산).
 */
public record OrderPricing(TradeType tradeType, BigDecimal executionPrice, BigDecimal feeRate) {

  // 수량 × 체결가 · 수수료 · 총액(매수는 수수료를 더하고 매도는 뺌)
  public record OrderAmounts(BigDecimal tradeAmount, BigDecimal fee, BigDecimal total) {
  }

  // 직접 입력 가격은 슬리피지 없이 그대로, 계좌 수수료율이 없거나 음수면 기본 수수료율
  public static OrderPricing of(TradeType tradeType, PriceType priceType, BigDecimal marketPrice,
                                AccountBalanceDto account, BigDecimal defaultFeeRate) {
    BigDecimal executionPrice = priceType == PriceType.MANUAL ? marketPrice
      : SlippagePricing.apply(marketPrice, account.getSlippageRate(), tradeType);
    BigDecimal accountRate = account.getCommissionRate();
    return new OrderPricing(tradeType, executionPrice,
      accountRate == null || accountRate.signum() < 0 ? defaultFeeRate : accountRate);
  }

  // 센트 반올림한 금액
  public OrderAmounts amounts(BigDecimal quantity) {
    BigDecimal tradeAmount = Amounts.roundUsd(quantity.multiply(executionPrice));
    BigDecimal fee = Amounts.roundUsd(tradeAmount.multiply(feeRate));
    return new OrderAmounts(tradeAmount, fee,
      tradeType == TradeType.BUY ? tradeAmount.add(fee) : tradeAmount.subtract(fee));
  }

  // 수수료를 더한 총액이 잔액 안에 드는 가장 큰 정수 수량(이분 탐색, 체결가가 0 이면 0)
  public BigDecimal maxAffordable(BigDecimal balanceUsd) {
    if (executionPrice.signum() <= 0) {
      return BigDecimal.ZERO;
    }
    long low = 0;
    long high = balanceUsd.divide(executionPrice, 0, RoundingMode.DOWN).longValueExact();
    while (low < high) {
      long mid = low + (high - low + 1) / 2;
      if (amounts(BigDecimal.valueOf(mid)).total().compareTo(balanceUsd) <= 0) {
        low = mid;
      } else {
        high = mid - 1;
      }
    }
    return BigDecimal.valueOf(low);
  }
}
