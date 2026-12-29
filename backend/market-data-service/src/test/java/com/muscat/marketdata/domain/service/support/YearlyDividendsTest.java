package com.muscat.marketdata.domain.service.support;

import static org.assertj.core.api.Assertions.assertThat;

import com.muscat.marketdata.domain.model.DividendPayment;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

@DisplayName("종목별 1년 치 배당 합")
class YearlyDividendsTest {

  private static final LocalDate TODAY = LocalDate.of(2026, 12, 28);

  @ParameterizedTest(name = "{0}일 간격이면 {1}번")
  @DisplayName("배당락일 간격으로 정한 주기의 1년 횟수만큼만 더한다")
  @CsvSource({"7,52", "30,12", "91,4", "182,2", "365,1"})
  void sumsPaymentsPerYear(int gap, int perYear) {
    // 최근 3년
    List<DividendPayment> paid = every(gap, TODAY.minusDays(2), 1095 / gap);

    assertThat(total(paid)).isEqualByComparingTo(BigDecimal.valueOf(perYear));
  }

  @Test
  @DisplayName("1년 안에 배당락일이 한 번 더 들어와도 분기 배당은 네 번만 더한다")
  void quarterlyWithFiveDatesInYear() {
    List<DividendPayment> paid = dates("2025-09-05", "2025-12-29", "2026-03-06", "2026-06-05", "2026-09-04", "2026-12-04");

    assertThat(total(paid)).isEqualByComparingTo("4");
  }

  @Test
  @DisplayName("봄 · 여름 간격이 다른 반기 배당은 두 번만 더하고, 긴 간격 동안 멈춘 것으로 보지 않는다")
  void unevenHalfYearly() {
    List<DividendPayment> paid = dates("2024-04-11", "2024-08-05", "2025-04-11", "2025-08-04", "2026-04-10", "2026-08-10");

    assertThat(total(paid)).isEqualByComparingTo("2");
  }

  @ParameterizedTest(name = "{0}일 간격에 해마다 {1}번 추가")
  @DisplayName("정기 배당 사이에 해마다 얹어 주는 배당까지 1년 치를 더한다")
  @CsvSource({"91,1,5", "30,4,16"})
  void extraPayments(int gap, int extras, int perYear) {
    List<DividendPayment> paid = new ArrayList<>(every(gap, TODAY.minusDays(2), 1095 / gap));
    IntStream.range(0, extras * 3).forEach(i -> paid.add(one(TODAY.minusDays(14 + 365L * i / extras))));
    paid.sort(Comparator.comparing(DividendPayment::exDate));

    assertThat(total(paid)).isEqualByComparingTo(BigDecimal.valueOf(perYear));
  }

  @Test
  @DisplayName("해마다 정기 배당 바로 뒤에 얹는 배당은 마지막이 정기 배당인 동안에도 1년 치에 든다")
  void extraPaymentRightAfterRegular() {
    List<DividendPayment> paid = dates("2024-12-20", "2025-02-10", "2025-05-12", "2025-08-11", "2025-11-10", "2025-12-19",
      "2026-02-09", "2026-05-11", "2026-08-10", "2026-11-09");

    assertThat(total(paid)).isEqualByComparingTo("5");
  }

  @Test
  @DisplayName("간격이 아홉 달 · 석 달인 반기 배당은 마지막이 어느 쪽이든 두 번만 더한다")
  void halfYearlyWithNineMonthGap() {
    List<DividendPayment> paid = dates("2024-03-08", "2024-12-10", "2025-03-10", "2025-12-10", "2026-03-10", "2026-12-10");

    assertThat(total(paid)).isEqualByComparingTo("2");
    assertThat(YearlyDividends.bySymbol(paid.subList(0, 5), LocalDate.of(2026, 5, 1)).get("A")).isEqualByComparingTo("2");
  }

  @Test
  @DisplayName("해마다 있던 긴 간격만큼은 기다리고, 그보다 며칠 더 지나면 합이 없다")
  void waitsForLongestGap() {
    List<DividendPayment> paid = dates("2024-03-08", "2024-12-10", "2025-03-10", "2025-12-10", "2026-03-10");

    assertThat(YearlyDividends.bySymbol(paid, LocalDate.of(2026, 12, 11)).get("A")).isEqualByComparingTo("2");
    assertThat(YearlyDividends.bySymbol(paid, LocalDate.of(2026, 12, 20))).isEmpty();
  }

  @Test
  @DisplayName("배당을 오래 쉬었다 다시 준 종목은 쉰 기간만큼 기다리지 않는다")
  void doesNotWaitForPastSuspension() {
    List<DividendPayment> paid = new ArrayList<>(every(91, TODAY.minusDays(1000), 4));
    paid.addAll(every(91, TODAY.minusDays(200), 5));

    assertThat(total(paid)).isNull();
  }

  @Test
  @DisplayName("연 배당은 배당락일이 며칠 늦어도 한 번 치이고, 일러도 두 번 더하지 않는다")
  void yearlyShiftedDates() {
    assertThat(total(dates("2024-12-20", "2025-12-22"))).isEqualByComparingTo("1");
    assertThat(total(dates("2024-12-27", "2025-12-30", "2026-12-22"))).isEqualByComparingTo("1");
  }

  @Test
  @DisplayName("다음 배당락일이 올 때가 지났으면 합이 없다")
  void stoppedPayer() {
    assertThat(total(every(91, TODAY.minusDays(134), 8))).isEqualByComparingTo("4");
    assertThat(total(every(91, TODAY.minusDays(135), 8))).isNull();
  }

  @Test
  @DisplayName("배당이 한 번뿐이면 365일 안일 때만 그 금액이다")
  void singlePayment() {
    assertThat(total(every(1, TODAY.minusDays(364), 1))).isEqualByComparingTo("1");
    assertThat(total(every(1, TODAY.minusDays(365), 1))).isNull();
  }

  @Test
  @DisplayName("1년 횟수보다 적게 준 종목은 합이 없다")
  void newPayer() {
    assertThat(total(every(91, TODAY.minusDays(10), 3))).isNull();
  }

  @Test
  @DisplayName("종목마다 따로 계산한다")
  void perSymbol() {
    List<DividendPayment> paid = new ArrayList<>(every(91, TODAY.minusDays(10), 8));
    paid.add(new DividendPayment("KO", TODAY.minusDays(20), new BigDecimal("0.5")));

    assertThat(YearlyDividends.bySymbol(paid, TODAY))
      .isEqualTo(Map.of("A", new BigDecimal("4"), "KO", new BigDecimal("0.5")));
  }

  private static BigDecimal total(List<DividendPayment> paid) {
    return YearlyDividends.bySymbol(paid, TODAY).get("A");
  }

  // last 부터 gap 일 간격으로 거슬러 count 번
  private static List<DividendPayment> every(int gap, LocalDate last, int count) {
    return IntStream.range(0, count).mapToObj(i -> last.minusDays((long) gap * (count - 1 - i)))
      .map(YearlyDividendsTest::one).toList();
  }

  private static List<DividendPayment> dates(String... days) {
    return Stream.of(days).map(LocalDate::parse).map(YearlyDividendsTest::one).toList();
  }

  private static DividendPayment one(LocalDate day) {
    return new DividendPayment("A", day, BigDecimal.ONE);
  }
}
