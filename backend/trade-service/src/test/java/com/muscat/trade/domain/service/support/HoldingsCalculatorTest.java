package com.muscat.trade.domain.service.support;

import static org.assertj.core.api.Assertions.assertThat;

import com.muscat.trade.common.enums.type.TradeType;
import com.muscat.trade.domain.entity.Holdings;
import com.muscat.trade.domain.entity.Trade;
import java.math.BigDecimal;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("체결 하나를 보유에 반영")
class HoldingsCalculatorTest {

  private static Trade trade(TradeType type, String quantity, String price, String totalAmount) {
    return Trade.builder()
      .userId("user-1").accountId(20L).symbol("AAPL").tradeType(type)
      .quantity(new BigDecimal(quantity)).price(new BigDecimal(price))
      .totalAmount(new BigDecimal(totalAmount))
      .build();
  }

  private static Holdings holdings(String quantity, String avgPrice, String invested) {
    return Holdings.builder()
      .userId("user-1").accountId(20L).symbol("AAPL")
      .totalQuantity(new BigDecimal(quantity)).avgPurchasePrice(new BigDecimal(avgPrice))
      .totalInvestedAmount(new BigDecimal(invested))
      .build();
  }

  @Test
  @DisplayName("첫 매수는 체결가로 새 보유를 만들고, 투자금은 평균 단가처럼 수수료를 뺀 체결 금액이다")
  void apply_FirstBuy_CreatesHoldings() {
    HoldingsCalculator.Applied applied =
      HoldingsCalculator.apply(null, trade(TradeType.BUY, "10", "150.00", "1501.50"));

    assertThat(applied.uncovered()).isFalse();
    assertThat(applied.holdings().getTotalQuantity()).isEqualByComparingTo("10");
    assertThat(applied.holdings().getAvgPurchasePrice()).isEqualByComparingTo("150.00");
    assertThat(applied.holdings().getTotalInvestedAmount()).isEqualByComparingTo("1500.00");
  }

  @Test
  @DisplayName("같은 체결이면 첫 매수와 추가 매수가 투자금에 같은 금액을 더한다")
  void apply_FirstAndAdditionalBuy_SameBasis() {
    Holdings first = HoldingsCalculator.apply(null, trade(TradeType.BUY, "10", "150.00", "1501.50")).holdings();
    HoldingsCalculator.apply(first, trade(TradeType.BUY, "10", "150.00", "1501.50"));

    assertThat(first.getTotalInvestedAmount()).isEqualByComparingTo("3000.00");
    assertThat(first.getTotalInvestedAmount())
      .isEqualByComparingTo(first.getAvgPurchasePrice().multiply(first.getTotalQuantity()));
  }

  @Test
  @DisplayName("추가 매수는 평균 매수가를 투자금액 ÷ 수량(소수 6자리)으로 바꾼다")
  void apply_AdditionalBuy_WeightedAverage() {
    Holdings current = holdings("5", "140.00", "700.00");

    HoldingsCalculator.Applied applied =
      HoldingsCalculator.apply(current, trade(TradeType.BUY, "10", "150.00", "1501.50"));

    assertThat(applied.holdings()).isSameAs(current);
    assertThat(current.getTotalQuantity()).isEqualByComparingTo("15");
    assertThat(current.getAvgPurchasePrice()).isEqualByComparingTo("146.666667");
    assertThat(current.getTotalInvestedAmount()).isEqualByComparingTo("2200.00");
  }

  @Test
  @DisplayName("1달러 아래 체결을 여러 번 사도 평균 매수가가 투자금액 ÷ 수량과 같다")
  void apply_SubDollarBuys_AverageMatchesInvested() {
    Holdings current = HoldingsCalculator.apply(null, trade(TradeType.BUY, "100", "0.034935", "3.49")).holdings();
    assertThat(current.getAvgPurchasePrice()).isEqualByComparingTo("0.034935");

    HoldingsCalculator.apply(current, trade(TradeType.BUY, "100", "0.073200", "7.32"));
    assertThat(current.getAvgPurchasePrice()).isEqualByComparingTo("0.054068");

    // (3.4935 + 7.32 + 3 × 0.01) ÷ 203
    HoldingsCalculator.apply(current, trade(TradeType.BUY, "3", "0.010000", "0.03"));
    assertThat(current.getAvgPurchasePrice()).isEqualByComparingTo("0.053416");
    assertThat(current.getTotalInvestedAmount()).isEqualByComparingTo("10.8435");
  }

  @Test
  @DisplayName("수량으로 나누어떨어지지 않게 팔아도 남은 투자금액이 남은 수량 × 평균 매수가")
  void apply_PartialSell_KeepsCostPerShare() {
    Holdings third = holdings("3", "10000.00", "30000.00");
    HoldingsCalculator.apply(third, trade(TradeType.SELL, "1", "10000.00", "10000.00"));
    assertThat(third.getTotalInvestedAmount()).isEqualByComparingTo("20000");

    Holdings large = holdings("3000000", "0.020000", "60000.00");
    HoldingsCalculator.apply(large, trade(TradeType.SELL, "1", "0.020000", "0.02"));
    assertThat(large.getTotalInvestedAmount()).isEqualByComparingTo("59999.98");

    HoldingsCalculator.apply(large, trade(TradeType.SELL, "2999998", "0.020000", "59999.96"));
    assertThat(large.getTotalInvestedAmount()).isEqualByComparingTo("0.02");
  }

  @Test
  @DisplayName("부분 매도는 수량과 투자금액을 비율만큼 줄인다")
  void apply_PartialSell_ReducesProportionally() {
    Holdings current = holdings("10", "150.00", "1500.00");

    HoldingsCalculator.Applied applied =
      HoldingsCalculator.apply(current, trade(TradeType.SELL, "4", "160.00", "640.00"));

    assertThat(applied.uncovered()).isFalse();
    assertThat(current.getTotalQuantity()).isEqualByComparingTo("6");
    assertThat(current.getTotalInvestedAmount()).isEqualByComparingTo("900.00");
    assertThat(current.getAvgPurchasePrice()).isEqualByComparingTo("150.00");
  }

  @Test
  @DisplayName("전량 매도면 보유가 없어진다")
  void apply_FullSell_RemovesHoldings() {
    HoldingsCalculator.Applied applied = HoldingsCalculator.apply(
      holdings("10", "150.00", "1500.00"), trade(TradeType.SELL, "10", "160.00", "1600.00"));

    assertThat(applied.holdings()).isNull();
    assertThat(applied.uncovered()).isFalse();
  }

  @Test
  @DisplayName("보유보다 많이 팔거나 보유가 없으면 uncovered")
  void apply_Oversell_Uncovered() {
    assertThat(HoldingsCalculator.apply(
      holdings("3", "150.00", "450.00"), trade(TradeType.SELL, "4", "160.00", "640.00")).uncovered())
      .isTrue();
    assertThat(HoldingsCalculator.apply(
      null, trade(TradeType.SELL, "1", "160.00", "160.00")).uncovered())
      .isTrue();
  }
}
