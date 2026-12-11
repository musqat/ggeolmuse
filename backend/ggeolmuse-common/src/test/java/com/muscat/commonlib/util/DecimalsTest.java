package com.muscat.commonlib.util;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("BigDecimal 부호")
class DecimalsTest {

  @Test
  @DisplayName("양수 · 0 을 가르고 값이 없으면 어느 쪽도 아니다")
  void signs() {
    assertThat(Decimals.isPositive(new BigDecimal("0.01"))).isTrue();
    assertThat(Decimals.isPositive(BigDecimal.ZERO)).isFalse();
    assertThat(Decimals.isPositive(null)).isFalse();
    assertThat(Decimals.isZero(new BigDecimal("0.00"))).isTrue();
    assertThat(Decimals.isZero(null)).isFalse();
  }

  @Test
  @DisplayName("100 은 비율 계산에 쓰는 상수다")
  void hundred() {
    assertThat(Decimals.HUNDRED).isEqualByComparingTo("100");
  }
}
