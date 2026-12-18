package com.muscat.backtest.common.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.muscat.backtest.common.exception.BacktestException;
import java.time.Duration;
import java.util.concurrent.Semaphore;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

@DisplayName("BacktestRunLimiter 실행 자리")
class BacktestRunLimiterTest {

  private static final MockHttpServletRequest REQUEST = new MockHttpServletRequest();
  private static final MockHttpServletResponse RESPONSE = new MockHttpServletResponse();

  @Test
  @DisplayName("여러 자리를 쓰는 경로는 정한 수만큼 한 번에 받고 끝나면 그만큼 돌려준다")
  void heavyRunTakesSeveralSlots() {
    Semaphore slots = new Semaphore(10);
    BacktestRunLimiter grid = new BacktestRunLimiter(slots, 5, Duration.ZERO);

    assertThat(grid.preHandle(REQUEST, RESPONSE, null)).isTrue();
    assertThat(slots.availablePermits()).isEqualTo(5);

    grid.afterCompletion(REQUEST, RESPONSE, null, null);
    assertThat(slots.availablePermits()).isEqualTo(10);
  }

  @Test
  @DisplayName("한 자리 경로와 여러 자리 경로가 같은 자리를 나눠 써서 남은 자리가 모자라면 429 로 거절한다")
  void sharedSlotsRejectWhenShort() {
    Semaphore slots = new Semaphore(10);
    BacktestRunLimiter grid = new BacktestRunLimiter(slots, 5, Duration.ZERO);
    BacktestRunLimiter single = new BacktestRunLimiter(slots, 1, Duration.ZERO);

    grid.preHandle(REQUEST, RESPONSE, null);
    for (int i = 0; i < 4; i++) {
      single.preHandle(REQUEST, RESPONSE, null);
    }

    assertThat(slots.availablePermits()).isEqualTo(1);
    assertThatThrownBy(() -> grid.preHandle(REQUEST, RESPONSE, null)).isInstanceOf(BacktestException.class)
      .hasFieldOrPropertyWithValue("errorCode", "TOO_MANY_BACKTESTS");
    assertThat(slots.availablePermits()).isEqualTo(1);
  }
}
