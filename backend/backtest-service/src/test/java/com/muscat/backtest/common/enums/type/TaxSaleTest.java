package com.muscat.backtest.common.enums.type;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("양도세 낼 현금이 모자랄 때 처리")
class TaxSaleTest {

  @Test
  @DisplayName("SELL 일 때만 팔고 비우면 팔지 않는다")
  void sells() {
    assertThat(TaxSale.sells(TaxSale.SELL)).isTrue();
    assertThat(TaxSale.sells(TaxSale.NONE)).isFalse();
    assertThat(TaxSale.sells(null)).isFalse();
  }
}
