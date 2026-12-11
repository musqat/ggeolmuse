package com.muscat.commonlib.util;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.time.YearMonth;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("날짜")
class DatesTest {

  @Test
  @DisplayName("토 · 일만 주말이다")
  void weekend() {
    assertThat(Dates.isWeekend(LocalDate.of(2026, 12, 12))).isTrue();
    assertThat(Dates.isWeekend(LocalDate.of(2026, 12, 13))).isTrue();
    assertThat(Dates.isWeekend(LocalDate.of(2026, 12, 14))).isFalse();
  }

  @Test
  @DisplayName("그 달에 없는 날은 말일로, 1 아래는 1일로 맞춘다")
  void dayOfMonthIsClamped() {
    assertThat(Dates.dayOfMonth(YearMonth.of(2026, 2), 31)).isEqualTo(LocalDate.of(2026, 2, 28));
    assertThat(Dates.dayOfMonth(YearMonth.of(2026, 3), 0)).isEqualTo(LocalDate.of(2026, 3, 1));
    assertThat(Dates.dayOfMonth(YearMonth.of(2026, 3), 15)).isEqualTo(LocalDate.of(2026, 3, 15));
  }
}
