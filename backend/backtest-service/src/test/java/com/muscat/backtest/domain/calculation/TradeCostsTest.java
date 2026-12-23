package com.muscat.backtest.domain.calculation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.muscat.backtest.common.enums.response.BacktestResponse;
import com.muscat.backtest.common.exception.BacktestException;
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

  @Test
  @DisplayName("수수료는 거래 달러 × 수수료율을 센트로 반올림, 수수료율이 없으면 0")
  void fee() {
    assertThat(TradeCosts.of(new BigDecimal("0.0025"), null).fee(new BigDecimal("1234.56")))
      .isEqualTo(new BigDecimal("3.09"));
    assertThat(TradeCosts.NONE.fee(new BigDecimal("1234.56"))).isEqualByComparingTo("0");
  }

  @Test
  @DisplayName("판 한 건은 싸진 체결가 × 주식 수에서 매도 수수료를 센트로 반올림해 뺀 판 돈")
  void sell() {
    TradeCosts.Sale sale = TradeCosts.of(new BigDecimal("0.001"), new BigDecimal("0.01"))
      .sell(new BigDecimal("4"), new BigDecimal("120"));

    // 118.8 × 4 = 475.2, 수수료 0.4752 → 0.48
    assertThat(sale.price()).isEqualByComparingTo("118.8");
    assertThat(sale.fee()).isEqualByComparingTo("0.48");
    assertThat(sale.proceeds()).isEqualByComparingTo("474.72");
  }

  @Test
  @DisplayName("달러로 산 한 건은 수수료를 뺀 달러를 비싸진 체결가로 나눈 소수 주")
  void buyWithUsd() {
    TradeCosts.Purchase purchase = TradeCosts.of(new BigDecimal("0.01"), new BigDecimal("0.01"))
      .buyWithUsd(new BigDecimal("1000"), new BigDecimal("100"));

    // (1000 - 10) ÷ 101
    assertThat(purchase.price()).isEqualByComparingTo("101");
    assertThat(purchase.fee()).isEqualByComparingTo("10");
    assertThat(purchase.shares()).isEqualByComparingTo("9.80198020");
  }

  @Test
  @DisplayName("시장가가 0 이면 주식 수 계산 오류")
  void zeroPrice() {
    assertThatThrownBy(() -> TradeCosts.NONE.buyWithUsd(BigDecimal.TEN, BigDecimal.ZERO))
      .isInstanceOf(BacktestException.class)
      .extracting("code").isEqualTo(BacktestResponse.SHARES_CALCULATION_ERROR);
  }

  @Test
  @DisplayName("팔 주식 수는 수수료가 없으면 모자란 달러 ÷ 가격을 소수 여덟째에서 올림")
  void sharesToSellWithoutFee() {
    // 258.92 ÷ 410 = 0.6315121951…
    assertThat(TradeCosts.NONE.sharesToSell(new BigDecimal("258.92"), new BigDecimal("410"), BigDecimal.TEN))
      .isEqualByComparingTo("0.63151220");
  }

  @Test
  @DisplayName("팔 주식 수는 수수료를 센트로 반올림해 빼도 판 돈이 모자란 달러 이상이 되는 수량")
  void sharesToSellCoverFeeRounding() {
    TradeCosts costs = TradeCosts.of(new BigDecimal("0.0025"), null);

    // (10 + 0.01) ÷ (1 × 0.9975) = 10.0350877192…
    BigDecimal shares = costs.sharesToSell(BigDecimal.TEN, BigDecimal.ONE, new BigDecimal("100"));

    assertThat(shares).isEqualByComparingTo("10.03508772");
    assertThat(costs.sell(shares, BigDecimal.ONE).proceeds()).isGreaterThanOrEqualTo(BigDecimal.TEN);
  }

  @Test
  @DisplayName("팔 주식 수가 보유보다 많으면 보유 전부")
  void sharesToSellCappedByHolding() {
    assertThat(TradeCosts.NONE.sharesToSell(new BigDecimal("434.92"), new BigDecimal("4"), new BigDecimal("61.25")))
      .isEqualByComparingTo("61.25");
  }
}
