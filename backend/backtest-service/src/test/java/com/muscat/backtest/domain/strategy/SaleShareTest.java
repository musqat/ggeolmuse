package com.muscat.backtest.domain.strategy;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("SaleShare 팔 몫")
class SaleShareTest {

  private static BigDecimal number(String value) {
    return new BigDecimal(value);
  }

  @Test
  @DisplayName("다시 맞추면 지금 보유 안에서 같은 주식 수를 판다")
  void rebasedKeepsShares() {
    SaleShare half = SaleShare.of(number("10"), number("0.5"), "부분 익절 +20%");

    assertThat(half.rebased(number("10")))
      .isEqualTo(new SaleShare(number("5.00000000"), false, "부분 익절 +20%"));
  }

  @Test
  @DisplayName("전량이었으면 지금 보유 전부, 지금 보유보다 많으면 지금 보유 전부를 판다")
  void rebasedAllOrCapped() {
    SaleShare all = SaleShare.of(number("10"), BigDecimal.ONE, "고점 대비 하락 매도 10.0%");
    SaleShare part = SaleShare.of(number("10"), number("0.5"), "부분 익절 +20%");

    assertThat(all.rebased(number("8")))
      .isEqualTo(new SaleShare(number("8"), true, "고점 대비 하락 매도 10.0%"));
    assertThat(part.rebased(number("4")))
      .isEqualTo(new SaleShare(number("4"), true, "부분 익절 +20%"));
  }
}
