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
  @DisplayName("다시 맞추면 같은 주식 수를 지금 원가의 같은 비율로 판다")
  void rebasedKeepsSharesAtCurrentCost() {
    SaleShare half = SaleShare.of(number("10"), number("1000"), number("0.5"), "부분 익절 +20%");

    assertThat(half.rebased(number("10"), number("1500")))
      .isEqualTo(new SaleShare(number("5.00000000"), number("750.00000000"), false, "부분 익절 +20%"));
  }

  @Test
  @DisplayName("전량이었으면 지금 보유와 원가 전부, 지금 보유보다 많으면 지금 보유 전부를 판다")
  void rebasedAllOrCapped() {
    SaleShare all = SaleShare.of(number("10"), number("1000"), BigDecimal.ONE, "고점 대비 하락 매도 10.0%");
    SaleShare part = SaleShare.of(number("10"), number("1000"), number("0.5"), "부분 익절 +20%");

    assertThat(all.rebased(number("8"), number("900")))
      .isEqualTo(new SaleShare(number("8"), number("900"), true, "고점 대비 하락 매도 10.0%"));
    assertThat(part.rebased(number("4"), number("400")))
      .isEqualTo(new SaleShare(number("4"), number("400"), true, "부분 익절 +20%"));
  }
}
