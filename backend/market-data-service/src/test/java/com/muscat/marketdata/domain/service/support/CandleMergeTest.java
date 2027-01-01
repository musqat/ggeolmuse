package com.muscat.marketdata.domain.service.support;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import com.muscat.marketdata.domain.entity.Candle;
import com.muscat.marketdata.domain.entity.Dividend;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

@DisplayName("일봉 · 배당 견주기")
class CandleMergeTest {

  private static final LocalDate DAY = LocalDate.of(2026, 12, 22);

  private static Candle candle(LocalDate date, String close, String adjustedClose, String split) {
    return Candle.builder().symbol("AAPL").date(date).currency("USD")
      .open(BigDecimal.TEN).high(BigDecimal.TEN).low(BigDecimal.TEN).close(new BigDecimal(close))
      .adjustedClose(new BigDecimal(adjustedClose)).volume(100L).dividendAmount(BigDecimal.ZERO)
      .splitCoefficient(new BigDecimal(split)).build();
  }

  private static Map<String, Candle> stored(Candle candle) {
    return Map.of(CandleMerge.key(candle), candle);
  }

  private static Map<String, Candle> storedOn(LocalDate... dates) {
    return Arrays.stream(dates).distinct().map(date -> candle(date, "10", "10", "1"))
      .collect(Collectors.toMap(CandleMerge::key, Function.identity()));
  }

  @ParameterizedTest(name = "받은 첫 봉 {0}일 앞의 봉 뒤 {1}일 빔 → 지움 {2}")
  @CsvSource({"1,30,false", "1,31,true", "3,117,true", "30,31,true", "31,365,false", "31,366,true"})
  @DisplayName("빈 구간이 받은 첫 봉에서 30일 안에 끝나면 30일, 더 앞이면 1년 넘게 비었을 때 그 앞이 옛 회사의 봉이다")
  void gapBeforeStoredBar(int daysBeforeFirst, int gapDays, boolean stale) {
    LocalDate adjacent = DAY.minusDays(daysBeforeFirst);
    LocalDate old = adjacent.minusDays(gapDays);

    List<LocalDate> dates = CandleMerge.datesBeforeGap(storedOn(old.minusDays(1), old, adjacent, DAY.minusDays(1), DAY),
      List.of(candle(DAY, "10", "10", "1")));

    assertThat(dates).isEqualTo(stale ? List.of(old.minusDays(1), old) : List.of());
  }

  @Test
  @DisplayName("1년 넘는 빈 구간이 둘이면 마지막 빈 구간 앞을 모두 돌려준다")
  void lastYearLongGapWins() {
    LocalDate first = LocalDate.of(2010, 5, 3);
    LocalDate second = LocalDate.of(2015, 5, 4);

    List<LocalDate> dates = CandleMerge.datesBeforeGap(storedOn(first, second, DAY.minusDays(20), DAY.minusDays(1)),
      List.of(candle(DAY, "10", "10", "1")));

    assertThat(dates).containsExactly(first, second);
  }

  private static Map<String, Candle> storedAll(Candle... candles) {
    return Arrays.stream(candles).collect(Collectors.toMap(CandleMerge::key, Function.identity()));
  }

  private static void assertShifts(List<CandleMerge.PriceShift> shifts, Object... datesAndRatios) {
    assertThat(shifts).hasSize(datesAndRatios.length / 2);
    for (int i = 0; i < shifts.size(); i++) {
      assertThat(shifts.get(i).date()).isEqualTo(datesAndRatios[2 * i]);
      assertThat(shifts.get(i).ratio()).isCloseTo(new BigDecimal((String) datesAndRatios[2 * i + 1]),
        within(new BigDecimal("0.000001")));
    }
  }

  @ParameterizedTest(name = "종가 {0} → {1}: 비율 {2}")
  @CsvSource({"10,350,35", "100,25,0.25"})
  @DisplayName("새 분할이면 겹치는 가장 이른 날의 종가가 바뀐 비율을 그 앞 봉에 곱한다")
  void priceShiftsByNewSplit(String before, String after, String ratio) {
    Map<String, Candle> existing = storedAll(candle(DAY.minusDays(1), before, before, "1"), candle(DAY, before, before, "1"));

    assertShifts(CandleMerge.priceShifts(existing, List.of(candle(DAY, after, after, "1"))), DAY, ratio);
  }

  @Test
  @DisplayName("수정 종가에만 들어간 지난 병합 둘은 어긋난 날마다 비율을 내고 배당 몫은 남긴다")
  void priceShiftsByMissedReverseSplits() {
    Map<String, Candle> existing = storedAll(
      candle(DAY.minusDays(4), "0.1", "36", "1"),
      candle(DAY.minusDays(3), "3", "36", "1"),
      candle(DAY.minusDays(2), "3", "36", "1"),
      candle(DAY, "40", "36", "1"));

    assertShifts(CandleMerge.priceShifts(existing, List.of(candle(DAY, "40", "36", "1"))),
      DAY, "13.3333333333", DAY.minusDays(3), "30");
  }

  @Test
  @DisplayName("지난 병합이 빠진 봉에 새 병합이 오면 새 비율과 빠진 비율을 따로 낸다")
  void priceShiftsByNewAndMissedSplit() {
    Map<String, Candle> existing = storedAll(
      candle(DAY.minusDays(1), "1", "20", "1"), candle(DAY, "20", "20", "1"));

    assertShifts(CandleMerge.priceShifts(existing, List.of(candle(DAY, "200", "200", "1"))), DAY, "10", DAY, "20");
  }

  @Test
  @DisplayName("수정 종가가 종가보다 낮거나 비슷하거나 앞쪽 봉이 없으면 곱할 비율이 없다")
  void noPriceShifts() {
    List<Candle> fetched = List.of(candle(DAY, "20", "20", "1"));

    assertThat(CandleMerge.priceShifts(storedAll(candle(DAY.minusDays(2), "40", "20", "1"),
      candle(DAY.minusDays(1), "20", "24", "1"), candle(DAY, "20", "20", "1")), fetched)).isEmpty();
    assertThat(CandleMerge.priceShifts(storedAll(candle(DAY, "20", "20", "1")), fetched)).isEmpty();
    assertThat(CandleMerge.priceShifts(storedOn(DAY.minusDays(1)), fetched)).isEmpty();
  }

  @Test
  @DisplayName("없는 날은 넣을 행으로, 값이 바뀐 날은 고친 날로 가른다")
  void merge() {
    Candle prev = candle(DAY, "10", "10", "1");
    Candle next = candle(DAY.plusDays(1), "11", "11", "1");

    CandleMerge.Result result = CandleMerge.merge(stored(prev), List.of(candle(DAY, "10.5", "10", "1"), next));

    assertThat(result.inserts()).containsExactly(next);
    assertThat(result.updatedDates()).containsExactly(DAY);
    assertThat(prev.getClose()).isEqualByComparingTo("10.5");
  }

  @ParameterizedTest(name = "종가 {0} · 수정 종가 {1} → 고침 {2}")
  @CsvSource({
    "100.000000004,100,false", "100.000000005,100,true",
    "100,100.001,false", "100,100.0011,true"
  })
  @DisplayName("종가는 소수 8자리, 수정 종가는 십만분의 1까지 같은 값으로 본다")
  void tolerance(String close, String adjustedClose, boolean updated) {
    CandleMerge.Result result = CandleMerge.merge(stored(candle(DAY, "100", "100", "1")),
      List.of(candle(DAY, close, adjustedClose, "1")));

    assertThat(result.updatedDates()).hasSize(updated ? 1 : 0);
  }

  @ParameterizedTest(name = "저장된 계수 {0} · 받은 계수 {1} → 새 분할 {2}")
  @CsvSource({"1,4,true", "4,4,false", "1,1,false"})
  @DisplayName("계수 1 이던 날에 다른 계수가 오면 새 분할이다")
  void newSplits(String before, String after, boolean expected) {
    List<Candle> found = CandleMerge.newSplits(stored(candle(DAY, "10", "10", before)),
      List.of(candle(DAY, "10", "10", after)));

    assertThat(found).hasSize(expected ? 1 : 0);
  }

  @ParameterizedTest(name = "주당 {0} → {1} · 분할일 {2} → {3}")
  @CsvSource({"0.40,0.10,2026-12-23,true", "0.40,0.11,2026-12-23,false", "0.40,0.10,2026-12-22,false"})
  @DisplayName("배당락일 뒤 분할 비율만큼만 바뀐 배당만 분할로만 바뀐 배당이다")
  void splitOnly(String before, String after, LocalDate splitDate, boolean expected) {
    Dividend row = Dividend.builder().symbol("AAPL").exDate(DAY).amount(new BigDecimal(after)).build();
    DividendMerge.Change change = new DividendMerge.Change(row, new BigDecimal(before));

    assertThat(change.isSplitOnly(List.of(candle(splitDate, "10", "10", "4")))).isEqualTo(expected);
  }

  @Test
  @DisplayName("없던 배당은 분할로만 바뀐 배당이 아니다")
  void newDividend() {
    Dividend row = Dividend.builder().symbol("AAPL").exDate(DAY).amount(BigDecimal.ONE).build();

    assertThat(new DividendMerge.Change(row, null).isSplitOnly(List.of(candle(DAY.plusDays(1), "10", "10", "4")))).isFalse();
  }
}
