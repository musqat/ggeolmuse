package com.muscat.backtest.common.util;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.Month;
import java.time.temporal.TemporalAdjusters;
import java.util.Set;

// 뉴욕 증권거래소 종일 휴장일
public final class UsMarketHolidays {

  // 국장 · 재난 임시 휴장
  private static final Set<LocalDate> SPECIAL = Set.of(
    LocalDate.of(2001, 9, 11), LocalDate.of(2001, 9, 12), LocalDate.of(2001, 9, 13), LocalDate.of(2001, 9, 14),
    LocalDate.of(2004, 6, 11), LocalDate.of(2007, 1, 2), LocalDate.of(2012, 10, 29), LocalDate.of(2012, 10, 30),
    LocalDate.of(2018, 12, 5), LocalDate.of(2025, 1, 9));

  // 준틴스 휴장이 시작된 해
  private static final int JUNETEENTH_FROM = 2022;

  private UsMarketHolidays() {}

  // 주말이 아닌 휴장일인지
  public static boolean isHoliday(LocalDate date) {
    if (SPECIAL.contains(date)) {
      return true;
    }
    int year = date.getYear();
    return date.equals(newYear(year))
      || date.equals(nth(year, Month.JANUARY, DayOfWeek.MONDAY, 3))
      || date.equals(nth(year, Month.FEBRUARY, DayOfWeek.MONDAY, 3))
      || date.equals(easter(year).minusDays(2))
      || date.equals(LocalDate.of(year, Month.MAY, 1).with(TemporalAdjusters.lastInMonth(DayOfWeek.MONDAY)))
      || year >= JUNETEENTH_FROM && date.equals(observed(LocalDate.of(year, Month.JUNE, 19)))
      || date.equals(observed(LocalDate.of(year, Month.JULY, 4)))
      || date.equals(nth(year, Month.SEPTEMBER, DayOfWeek.MONDAY, 1))
      || date.equals(nth(year, Month.NOVEMBER, DayOfWeek.THURSDAY, 4))
      || date.equals(observed(LocalDate.of(year, Month.DECEMBER, 25)));
  }

  // 새해가 일요일이면 월요일에 쉬고, 토요일이면 따로 쉬지 않음
  private static LocalDate newYear(int year) {
    LocalDate day = LocalDate.of(year, Month.JANUARY, 1);
    return day.getDayOfWeek() == DayOfWeek.SUNDAY ? day.plusDays(1) : day;
  }

  // 토요일이면 앞 금요일, 일요일이면 다음 월요일
  private static LocalDate observed(LocalDate day) {
    return switch (day.getDayOfWeek()) {
      case SATURDAY -> day.minusDays(1);
      case SUNDAY -> day.plusDays(1);
      default -> day;
    };
  }

  // 그 달 n 번째 요일
  private static LocalDate nth(int year, Month month, DayOfWeek day, int n) {
    return LocalDate.of(year, month, 1).with(TemporalAdjusters.dayOfWeekInMonth(n, day));
  }

  // 그레고리력 부활절(Meeus 알고리즘)
  private static LocalDate easter(int year) {
    int a = year % 19;
    int b = year / 100;
    int c = year % 100;
    int f = (b + 8) / 25;
    int g = (b - f + 1) / 3;
    int h = (19 * a + b - b / 4 - g + 15) % 30;
    int l = (32 + 2 * (b % 4) + 2 * (c / 4) - h - c % 4) % 7;
    int m = (a + 11 * h + 22 * l) / 451;
    int n = h + l - 7 * m + 114;
    return LocalDate.of(year, n / 31, n % 31 + 1);
  }
}
