package com.muscat.backtest.common.util;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

@DisplayName("Settlement 판 거래의 국내 결제일(미국 휴장 · 한국 연말 휴장을 건너뜀)")
class SettlementTest {

  @Test
  @DisplayName("2024-05-28 부터는 다음 미국 거래일이고, 그날이 한국 연말 휴장이면 다음 한국 영업일이라 2024-12-27 은 12월 30일, 2024-12-30 은 2025-01-02 이다")
  void tPlusOneRollsOverKoreaYearEndClosure() {
    assertThat(Settlement.date(LocalDate.of(2024, 12, 27))).isEqualTo(LocalDate.of(2024, 12, 30));
    assertThat(Settlement.date(LocalDate.of(2024, 12, 30))).isEqualTo(LocalDate.of(2025, 1, 2));
  }

  @Test
  @DisplayName("2025-12-31 에 판 거래는 미국 새해 휴장을 건너 2026-01-02, 2025-12-30 에 판 거래도 한국 연말 휴장 · 새해를 건너 2026-01-02 이다")
  void newYearHolidays() {
    assertThat(Settlement.date(LocalDate.of(2025, 12, 31))).isEqualTo(LocalDate.of(2026, 1, 2));
    assertThat(Settlement.date(LocalDate.of(2025, 12, 30))).isEqualTo(LocalDate.of(2026, 1, 2));
  }

  @Test
  @DisplayName("2024-05-28 전은 둘째 미국 거래일이라 2023-12-26 은 12월 28일, 한국 연말 휴장(12월 31일이 일요일이라 12월 29일)에 닿는 2023-12-27 은 2024-01-02 이다")
  void tPlusTwoBeforeMay2024() {
    assertThat(Settlement.date(LocalDate.of(2023, 12, 26))).isEqualTo(LocalDate.of(2023, 12, 28));
    assertThat(Settlement.date(LocalDate.of(2023, 12, 27))).isEqualTo(LocalDate.of(2024, 1, 2));
  }

  @Test
  @DisplayName("2024-05-24 금요일에 판 거래는 메모리얼 데이 5월 27일을 건너 둘째 거래일 5월 29일, 2024-05-28 에 판 거래는 다음 거래일 5월 29일이다")
  void switchesOnMay28() {
    assertThat(Settlement.date(LocalDate.of(2024, 5, 24))).isEqualTo(LocalDate.of(2024, 5, 29));
    assertThat(Settlement.date(LocalDate.of(2024, 5, 28))).isEqualTo(LocalDate.of(2024, 5, 29));
  }

  @Test
  @DisplayName("2017-09-05 전은 셋째 미국 거래일이라 2017-09-01 은 노동절을 건너 9월 7일, 2017-09-05 는 둘째 거래일 9월 7일이다")
  void tPlusThreeBeforeSeptember2017() {
    assertThat(Settlement.date(LocalDate.of(2017, 9, 1))).isEqualTo(LocalDate.of(2017, 9, 7));
    assertThat(Settlement.date(LocalDate.of(2017, 9, 5))).isEqualTo(LocalDate.of(2017, 9, 7));
  }

  @Test
  @DisplayName("T+3 시기의 2016-12-27 은 한국 연말 휴장 12월 30일에 닿아 2017-01-02 이다")
  void tPlusThreeRollsOverKoreaYearEndClosure() {
    assertThat(Settlement.date(LocalDate.of(2016, 12, 27))).isEqualTo(LocalDate.of(2017, 1, 2));
  }

  @Test
  @DisplayName("1995-06-07 전은 다섯째 미국 거래일이라 1995-06-06 은 6월 13일, 1995-06-07 은 셋째 거래일 6월 12일이다")
  void tPlusFiveBeforeJune1995() {
    assertThat(Settlement.date(LocalDate.of(1995, 6, 6))).isEqualTo(LocalDate.of(1995, 6, 13));
    assertThat(Settlement.date(LocalDate.of(1995, 6, 7))).isEqualTo(LocalDate.of(1995, 6, 12));
  }

  @Test
  @DisplayName("주말은 건너뛰어 금요일에 판 거래의 결제일은 다음 월요일이다")
  void skipsWeekend() {
    assertThat(Settlement.date(LocalDate.of(2025, 6, 13))).isEqualTo(LocalDate.of(2025, 6, 16));
  }

  @ParameterizedTest(name = "{0} 에 판 거래의 결제일은 {1}")
  @DisplayName("미국 휴장일(관측일 포함)과 임시 휴장일은 건너뛴다")
  @CsvSource({
    "2025-01-08, 2025-01-10",  // 카터 전 대통령 국장 임시 휴장
    "2025-01-17, 2025-01-21",  // 마틴 루서 킹 데이(1월 셋째 월요일)
    "2025-02-14, 2025-02-18",  // 대통령의 날(2월 셋째 월요일)
    "2025-04-17, 2025-04-21",  // 성금요일
    "2024-03-28, 2024-04-02",  // 성금요일 3월 29일, T+2
    "2019-04-18, 2019-04-23",  // 성금요일 4월 19일, T+2
    "2025-06-18, 2025-06-20",  // 준틴스
    "2020-06-18, 2020-06-22",  // 준틴스 휴장 전 해, T+2
    "2022-12-30, 2023-01-04",  // 새해가 일요일이라 1월 2일 월요일 휴장, T+2
    "2026-07-02, 2026-07-06",  // 독립기념일이 토요일이라 7월 3일 금요일 휴장
    "2025-08-29, 2025-09-02",  // 노동절(9월 첫 월요일)
    "2025-11-26, 2025-11-28",  // 추수감사절(11월 넷째 목요일)
    "2027-12-23, 2027-12-27",  // 성탄절이 토요일이라 12월 24일 금요일 휴장
    "2022-12-23, 2022-12-28",  // 성탄절이 일요일이라 12월 26일 월요일 휴장, T+2
    "2021-12-30, 2022-01-03"   // 새해가 토요일이라 12월 31일 금요일은 거래일, T+2
  })
  void skipsUsHolidays(LocalDate traded, LocalDate settled) {
    assertThat(Settlement.date(traded)).isEqualTo(settled);
  }

  @ParameterizedTest(name = "{0} 해의 한국 연말 휴장은 {1}")
  @DisplayName("한국 연말 휴장은 12월 31일, 주말이면 그 앞 금요일이다")
  @CsvSource({"2024, 2024-12-31", "2022, 2022-12-30", "2023, 2023-12-29"})
  void koreaYearEndClosure(int year, LocalDate closed) {
    assertThat(Settlement.koreaYearEndClosure(year)).isEqualTo(closed);
  }
}
