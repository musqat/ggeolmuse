package com.muscat.backtest.domain.calculation;

import static org.assertj.core.api.Assertions.assertThat;

import com.muscat.backtest.domain.dto.response.DailyValue;
import com.muscat.backtest.domain.dto.response.RelativeMetrics;
import com.muscat.backtest.domain.model.Deposit;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.NavigableMap;
import java.util.TreeMap;
import org.assertj.core.data.Offset;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("RelativeMetricsCalculator 지수와의 관계")
class RelativeMetricsCalculatorTest {

  private static final LocalDate START = LocalDate.of(2023, 1, 2);

  // 하루걸러 +1% · -0.5% 인 지수 수익률에 배수를 곱하고 날마다 더함 값을 더한 지수
  private static NavigableMap<LocalDate, Double> growth(int days, double times, double plus) {
    NavigableMap<LocalDate, Double> growth = new TreeMap<>();
    double level = 1;
    growth.put(START, level);
    for (int i = 1; i <= days; i++) {
      level *= 1 + times * (i % 2 == 0 ? 0.01 : -0.005) + plus;
      growth.put(START.plusDays(i), level);
    }
    return growth;
  }

  @Test
  @DisplayName("지수의 두 배로 움직이면 베타 2 · 상관계수 1 이고 알파는 무위험 수익률만큼")
  void doubled() {
    RelativeMetrics metrics = RelativeMetricsCalculator.of(growth(400, 2, 0), growth(400, 1, 0));

    assertThat(metrics.beta()).isEqualByComparingTo("2");
    assertThat(metrics.correlation()).isEqualByComparingTo("1");
    // 2m - 3 - 2(m - 3) = 3
    assertThat(metrics.alpha()).isEqualByComparingTo("3");
    // 초과 수익이 지수 수익률 그대로라 편차 0.75% × √252
    assertThat(metrics.trackingError()).isCloseTo(new BigDecimal("11.92"), Offset.offset(new BigDecimal("0.03")));
    assertThat(metrics.informationRatio()).isCloseTo(new BigDecimal("5.28"), Offset.offset(new BigDecimal("0.03")));
  }

  @Test
  @DisplayName("지수와 똑같이 움직이면 추적 오차 0 이고 정보 비율은 없음")
  void same() {
    RelativeMetrics metrics = RelativeMetricsCalculator.of(growth(400, 1, 0), growth(400, 1, 0));

    assertThat(metrics.beta()).isEqualByComparingTo("1");
    assertThat(metrics.alpha()).isEqualByComparingTo("0");
    assertThat(metrics.trackingError()).isEqualByComparingTo("0");
    assertThat(metrics.informationRatio()).isNull();
  }

  @Test
  @DisplayName("같이 있는 날이 사흘보다 적거나 지수가 움직이지 않으면 없음")
  void nothingToCompare() {
    assertThat(RelativeMetricsCalculator.of(growth(1, 1, 0), growth(1, 1, 0))).isNull();
    assertThat(RelativeMetricsCalculator.of(growth(400, 1, 0), growth(400, 0, 0))).isNull();
  }

  @Test
  @DisplayName("쉬는 날 넣은 돈까지 다음 가치에서 빼고 수익률을 이어 곱한다")
  void growthWithoutDeposits() {
    List<DailyValue> values = List.of(value(0, "100"), value(1, "110"), value(4, "261"));
    List<Deposit> deposits = List.of(deposit(0, "100"), deposit(3, "129"));

    // 110 ÷ 100, (261 - 129) ÷ 110
    assertThat(RelativeMetricsCalculator.growthUsd(values, deposits).values())
      .usingElementComparator((a, b) -> Math.abs(a - b) < 1e-9 ? 0 : Double.compare(a, b))
      .containsExactly(1.0, 1.1, 1.32);
  }

  @Test
  @DisplayName("넣은 환율과 그날 평가 환율이 달라도 원화 수익률에는 환율이 바뀐 만큼만 남는다")
  void growthKrwIgnoresDepositRateGap() {
    // 주가는 그대로, 1,300원에 1,000달러씩 두 번 넣고 평가 환율은 1,300 → 1,365
    List<DailyValue> values = List.of(
      new DailyValue(START, new BigDecimal("1000"), new BigDecimal("1300000")),
      new DailyValue(START.plusDays(1), new BigDecimal("2000"), new BigDecimal("2730000")));
    List<Deposit> deposits = List.of(
      new Deposit(START, new BigDecimal("1300000"), new BigDecimal("1300")),
      new Deposit(START.plusDays(1), new BigDecimal("1300000"), new BigDecimal("1300")));

    assertThat(RelativeMetricsCalculator.growthKrw(values, deposits).values())
      .usingElementComparator((a, b) -> Math.abs(a - b) < 1e-9 ? 0 : Double.compare(a, b))
      .containsExactly(1.0, 1.05);
  }

  private static DailyValue value(int day, String usd) {
    return new DailyValue(START.plusDays(day), new BigDecimal(usd), new BigDecimal(usd));
  }

  private static Deposit deposit(int day, String krw) {
    return new Deposit(START.plusDays(day), new BigDecimal(krw), BigDecimal.ONE);
  }
}
