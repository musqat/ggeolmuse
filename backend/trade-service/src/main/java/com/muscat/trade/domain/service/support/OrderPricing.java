package com.muscat.trade.domain.service.support;

import com.muscat.commonlib.util.Amounts;
import com.muscat.trade.common.constants.TradeScales;
import com.muscat.trade.common.enums.type.PriceType;
import com.muscat.trade.common.enums.type.TradeType;
import com.muscat.trade.common.util.SlippagePricing;
import com.muscat.trade.domain.dto.account.AccountBalanceDto;
import com.muscat.trade.domain.entity.Holdings;
import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * 주문 한 건의 체결가와 수수료율(주문과 거래 가능 수량이 같은 식으로 계산).
 */
public record OrderPricing(TradeType tradeType, BigDecimal executionPrice, BigDecimal feeRate) {

  // 수량 × 체결가 · 수수료 · 총액(매수는 수수료를 더하고 매도는 뺌)
  public record OrderAmounts(BigDecimal tradeAmount, BigDecimal fee, BigDecimal total) {
  }

  // 체결가는 저장하는 자리로 반올림, 직접 입력 가격은 슬리피지 없이 그대로, 계좌 수수료율이 없거나 음수면 기본 수수료율
  public static OrderPricing of(TradeType tradeType, PriceType priceType, BigDecimal marketPrice,
                                AccountBalanceDto account, BigDecimal defaultFeeRate) {
    BigDecimal executionPrice = priceType == PriceType.MANUAL ? marketPrice
      : SlippagePricing.apply(marketPrice, account.getSlippageRate(), tradeType);
    BigDecimal accountRate = account.getCommissionRate();
    return new OrderPricing(tradeType, executionPrice.setScale(TradeScales.PRICE, RoundingMode.HALF_UP),
      accountRate == null || accountRate.signum() < 0 ? defaultFeeRate : accountRate);
  }

  // 센트 반올림한 금액
  public OrderAmounts amounts(BigDecimal quantity) {
    BigDecimal tradeAmount = Amounts.roundUsd(quantity.multiply(executionPrice));
    BigDecimal fee = Amounts.roundUsd(tradeAmount.multiply(feeRate));
    return new OrderAmounts(tradeAmount, fee,
      tradeType == TradeType.BUY ? tradeAmount.add(fee) : tradeAmount.subtract(fee));
  }

  // 수수료를 더한 총액이 잔액 안에 드는 가장 큰 정수 수량(이분 탐색, 보유한 수량을 더해 보유량 칸을 넘지 않음, 체결가가 0 이면 0)
  public BigDecimal maxAffordable(BigDecimal balanceUsd, BigDecimal held) {
    if (executionPrice.signum() <= 0) {
      return BigDecimal.ZERO;
    }
    long low = 0;
    long high = balanceUsd.divide(executionPrice, 0, RoundingMode.DOWN).min(Holdings.MAX_QUANTITY.subtract(held))
      .max(BigDecimal.ZERO).longValue();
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
