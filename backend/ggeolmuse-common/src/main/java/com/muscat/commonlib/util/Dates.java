package com.muscat.commonlib.util;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.YearMonth;

// 주말 · 달의 날짜 맞추기
public final class Dates {

  private Dates() {}

  public static boolean isWeekend(LocalDate date) {
    DayOfWeek day = date.getDayOfWeek();
    return day == DayOfWeek.SATURDAY || day == DayOfWeek.SUNDAY;
  }

  // 그 달의 day 일(1 아래는 1일, 말일 넘으면 말일)
  public static LocalDate dayOfMonth(YearMonth month, int day) {
    return month.atDay(Math.max(1, Math.min(day, month.lengthOfMonth())));
  }
}
