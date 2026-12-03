package com.muscat.backtest.common.util;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.Month;

// 판 거래의 국내 결제일: 체결일 뒤 1 미국 거래일(2024-05-28 전은 2, 2017-09-05 전은 3, 1995-06-07 전은 5), 그날이 해가 바뀌는 한국 휴장(연말 휴장 · 1월 1일)이면 다음 한국 영업일
public final class Settlement {

  // 결제 주기가 T+1 · T+2 · T+3 이 된 첫 거래일
  private static final LocalDate T_PLUS_ONE_FROM = LocalDate.of(2024, 5, 28);
  private static final LocalDate T_PLUS_TWO_FROM = LocalDate.of(2017, 9, 5);
  private static final LocalDate T_PLUS_THREE_FROM = LocalDate.of(1995, 6, 7);

  private Settlement() {}

  // 그 날짜에 판 거래의 결제일
  public static LocalDate date(LocalDate tradeDate) {
    LocalDate day = tradeDate;
    for (int left = cycle(tradeDate); left > 0; left--) {
      day = day.plusDays(1);
      while (weekend(day) || UsMarketHolidays.isHoliday(day)) {
        day = day.plusDays(1);
      }
    }
    while (weekend(day) || day.equals(koreaYearEndClosure(day.getYear()))
      || day.getMonth() == Month.JANUARY && day.getDayOfMonth() == 1) {
      day = day.plusDays(1);
    }
    return day;
  }

  // 그 날짜 체결의 결제까지 미국 거래일 수
  private static int cycle(LocalDate tradeDate) {
    if (!tradeDate.isBefore(T_PLUS_ONE_FROM)) {
      return 1;
    }
    if (!tradeDate.isBefore(T_PLUS_TWO_FROM)) {
      return 2;
    }
    return tradeDate.isBefore(T_PLUS_THREE_FROM) ? 5 : 3;
  }

  // 한국 증시 연말 휴장일(12월 31일, 주말이면 그 앞 금요일)
  public static LocalDate koreaYearEndClosure(int year) {
    LocalDate day = LocalDate.of(year, Month.DECEMBER, 31);
    while (weekend(day)) {
      day = day.minusDays(1);
    }
    return day;
  }

  private static boolean weekend(LocalDate day) {
    return day.getDayOfWeek() == DayOfWeek.SATURDAY || day.getDayOfWeek() == DayOfWeek.SUNDAY;
  }
}
