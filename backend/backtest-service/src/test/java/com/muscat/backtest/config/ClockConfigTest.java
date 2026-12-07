package com.muscat.backtest.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.ZoneId;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("오늘 날짜 시계")
class ClockConfigTest {

  @Test
  @DisplayName("오늘은 파드 시간대와 상관없이 뉴욕 날짜다(한국 오전에 미국 장이 안 열린 날을 오늘로 보지 않음)")
  void newYorkToday() {
    assertThat(new ClockConfig().clock().getZone()).isEqualTo(ZoneId.of("America/New_York"));
  }
}
