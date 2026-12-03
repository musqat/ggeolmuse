package com.muscat.backtest.domain.strategy;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

@DisplayName("SignalAction 신호 줄 하루 판단")
class SignalActionTest {

  @ParameterizedTest(name = "보유 {0} · 신호 {1} · 살 수 있음 {2} · 다음 시가 {3} → {4}")
  @CsvSource({
    "true,  false, true,  false, SELL_NOW",
    "true,  false, false, true,  ORDER_SELL",
    "false, true,  true,  false, BUY_NOW",
    "false, true,  true,  true,  ORDER_BUY",
    "false, true,  false, false, NONE",
    "false, true,  false, true,  NONE",
    "true,  true,  true,  false, NONE",
    "false, false, true,  true,  NONE"
  })
  @DisplayName("신호와 보유가 어긋나면 체결 시점대로 지금 사고팔거나 다음 거래일 주문을 낸다")
  void decides(boolean holding, boolean wanted, boolean buyable, boolean nextOpen, SignalAction expected) {
    assertThat(SignalAction.of(holding, wanted, buyable, nextOpen)).isEqualTo(expected);
  }

  @Test
  @DisplayName("다음 거래일 주문만 신호 난 날과 매수 여부를 담은 주문이 된다")
  void order() {
    LocalDate date = LocalDate.of(2024, 3, 4);

    assertThat(SignalAction.ORDER_BUY.order(date)).isEqualTo(new SignalOrder(date, true));
    assertThat(SignalAction.ORDER_SELL.order(date)).isEqualTo(new SignalOrder(date, false));
    assertThat(SignalAction.BUY_NOW.order(date)).isNull();
    assertThat(SignalAction.NONE.order(date)).isNull();
  }
}
