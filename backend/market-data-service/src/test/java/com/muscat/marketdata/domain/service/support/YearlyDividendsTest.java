package com.muscat.marketdata.domain.service.support;

import static org.assertj.core.api.Assertions.assertThat;

import com.muscat.marketdata.domain.model.DividendPayment;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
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
