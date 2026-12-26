package com.muscat.trade.domain.service.support;

import static org.assertj.core.api.Assertions.assertThat;

import com.muscat.trade.common.enums.type.PriceType;
import com.muscat.trade.common.enums.type.TradeType;
import com.muscat.trade.domain.dto.account.AccountBalanceDto;
import com.muscat.trade.domain.service.support.OrderPricing.OrderAmounts;
import java.math.BigDecimal;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

@DisplayName("주문 체결가 · 금액 계산")
class OrderPricingTest {

  private static final BigDecimal DEFAULT_FEE_RATE = new BigDecimal("0.0025");

  private static OrderPricing pricing(TradeType tradeType, PriceType priceType, String price, String feeRate,
                                      String slippageRate) {
    AccountBalanceDto account = AccountBalanceDto.builder()
      .commissionRate(feeRate == null ? null : new BigDecimal(feeRate))
      .slippageRate(slippageRate == null ? null : new BigDecimal(slippageRate)).build();
    return OrderPricing.of(tradeType, priceType, new BigDecimal(price), account, DEFAULT_FEE_RATE);
  }

  @ParameterizedTest(name = "{0} · {1} · 슬리피지 {2} → {3}")
  @DisplayName("체결가는 매수면 비싸게 매도면 싸게, 직접 입력 가격과 슬리피지가 없는 계좌는 받은 가격 그대로")
  @CsvSource({
    "BUY, CLOSE, 0.001, 100.10",
    "SELL, CLOSE, 0.001, 99.90",
    "BUY, MANUAL, 0.001, 100.00",
    "BUY, CLOSE, , 100.00",
    "BUY, CLOSE, -0.001, 100.00"})
  void executionPrice(TradeType tradeType, PriceType priceType, String slippageRate, BigDecimal expected) {
    assertThat(pricing(tradeType, priceType, "100.00", "0", slippageRate).executionPrice())
      .isEqualByComparingTo(expected);
  }

  @ParameterizedTest(name = "{0} {1} · 슬리피지 {2} → {3}")
  @DisplayName("체결가는 가격대와 상관없이 체결가 칸 자리(소수 6자리)로 반올림, 일곱째 자리 5 는 올림")
  @CsvSource({
    "BUY, 0.0349, 0.001, 0.034935",
    "BUY, 0.0351, 0.001, 0.035135",
    "SELL, 0.0149, 0.001, 0.014885",
    "BUY, 0.004, 0.001, 0.004004",
    "BUY, 1.00, 0.001, 1.001000",
    "BUY, 4.996, 0.001, 5.000996",
    "SELL, 115.85, 0.001, 115.734150",
    "BUY, 0.0349344, , 0.034934",
    "BUY, 0.0349345, , 0.034935",
    "SELL, 0.0000004, 0.001, 0.000000"})
  void executionPriceScale(TradeType tradeType, String price, String slippageRate, BigDecimal expected) {
    assertThat(pricing(tradeType, PriceType.CLOSE, price, "0", slippageRate).executionPrice()).isEqualTo(expected);
  }

  @ParameterizedTest(name = "{0}주 · 가격 {1} → {2} · 수수료 {3}")
  @DisplayName("1달러 아래 체결가도 금액 · 수수료는 센트 반올림, 0.5센트부터 1센트")
  @CsvSource({
    "100, 0.0349, 3.49, 0.01",
    "1, 0.0349, 0.03, 0.00",
    "1, 0.004995, 0.01, 0.00",
    "1, 0.004994, 0.00, 0.00",
    "1000000, 0.0349, 34935.00, 87.34"})
  void subDollarAmounts(BigDecimal quantity, String price, BigDecimal tradeAmount, BigDecimal fee) {
    assertThat(pricing(TradeType.BUY, PriceType.CLOSE, price, null, "0.001").amounts(quantity))
      .isEqualTo(new OrderAmounts(tradeAmount, fee, tradeAmount.add(fee)));
  }

  @ParameterizedTest(name = "수수료율 {0} → {1}")
  @DisplayName("수수료는 계좌 수수료율로, 없거나 음수면 기본 수수료율로 센트 반올림")
  @CsvSource({"0.001, 0.09", "0, 0.00", ", 0.22", "-0.1, 0.22"})
  void fee(String feeRate, BigDecimal expected) {
    assertThat(pricing(TradeType.BUY, PriceType.CLOSE, "8.98", feeRate, null).amounts(BigDecimal.TEN).fee())
      .isEqualTo(expected);
  }

  @Test
  @DisplayName("총액은 매수면 수수료를 더하고 매도면 뺀다")
  void total() {
    assertThat(pricing(TradeType.BUY, PriceType.CLOSE, "99.90", null, null).amounts(BigDecimal.TEN))
      .isEqualTo(new OrderAmounts(new BigDecimal("999.00"), new BigDecimal("2.50"), new BigDecimal("1001.50")));
    assertThat(pricing(TradeType.SELL, PriceType.CLOSE, "99.90", null, null).amounts(BigDecimal.TEN))
      .isEqualTo(new OrderAmounts(new BigDecimal("999.00"), new BigDecimal("2.50"), new BigDecimal("996.50")));
  }

  @ParameterizedTest(name = "잔액 {0} · 가격 {1} → {2}주")
  @DisplayName("살 수 있는 수량은 수수료까지 더한 총액이 잔액 안에 들고 보유량 칸에 들어가는 가장 큰 정수")
  @CsvSource({
    "100.35, 10.01, 10",
    "100.34, 10.01, 9",
    "90.01, 8.98, 9",
    "5.00, 8.97, 0",
    "0.00, 8.97, 0",
    "100.00, 0.00, 0",
    "1.00, 0.0349, 28",
    "1000000.00, 0.0009, 999999999",
    "9999999999999.99, 0.000001, 999999999"})
  void maxAffordable(BigDecimal balance, String price, BigDecimal expected) {
    assertThat(pricing(TradeType.BUY, PriceType.CLOSE, price, null, null).maxAffordable(balance, BigDecimal.ZERO))
      .isEqualByComparingTo(expected);
  }

  @Test
  @DisplayName("살 수 있는 수량에서 이미 보유한 만큼을 보유량 칸에서 뺀다")
  void maxAffordable_SubtractsHeld() {
    OrderPricing pricing = pricing(TradeType.BUY, PriceType.CLOSE, "0.000001", null, null);
    BigDecimal balance = new BigDecimal("9999999999999.99");

    assertThat(pricing.maxAffordable(balance, new BigDecimal("400000000.5"))).isEqualByComparingTo("599999999");
    assertThat(pricing.maxAffordable(balance, new BigDecimal("999999999.999999"))).isEqualByComparingTo("0");
  }
}
