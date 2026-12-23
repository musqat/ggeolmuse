package com.muscat.backtest.domain.calculation;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

@DisplayName("TradeCosts 수수료 · 슬리피지")
class TradeCostsTest {

  private static TradeCosts slippage(String rate) {
    return TradeCosts.of(null, rate == null ? null : new BigDecimal(rate));
  }

  @ParameterizedTest(name = "시장가 {0} · 슬리피지율 {1}: 매수 {2} · 매도 {3}")
  @CsvSource({"100, 0.001, 100.1, 99.9", "0.0098, 0.001, 0.0098098, 0.0097902", "250.37, 0.01, 252.8737, 247.8663"})
  @DisplayName("체결가는 매수가 슬리피지율만큼 비싸고 매도가 슬리피지율만큼 싸며 값이 싼 종목도 차이가 남음")
  void slips(String market, String rate, String buy, String sell) {
    assertThat(slippage(rate).buyPrice(new BigDecimal(market))).isEqualByComparingTo(buy);
    assertThat(slippage(rate).sellPrice(new BigDecimal(market))).isEqualByComparingTo(sell);
  }

  @ParameterizedTest
  @CsvSource(value = {"null", "0", "0.000"}, nullValues = "null")
  @DisplayName("슬리피지율이 없거나 0 이면 시장가를 자리수까지 그대로 돌려줌")
  void keepsMarketPrice(String rate) {
    BigDecimal market = new BigDecimal("123.4567891234");

    assertThat(slippage(rate).buyPrice(market)).isEqualTo(market);
    assertThat(slippage(rate).sellPrice(market)).isEqualTo(market);
  }

  @Test
  @DisplayName("팔아 남는 비율은 슬리피지를 뺀 값에서 매도 수수료를 뺀 비율이고 비운 비용은 1")
  void keptOnSale() {
    assertThat(TradeCosts.of(new BigDecimal("0.0025"), new BigDecimal("0.001")).keptOnSale())
      .isEqualByComparingTo("0.9965025");
    assertThat(TradeCosts.NONE.keptOnSale()).isEqualByComparingTo("1");
  }
}
