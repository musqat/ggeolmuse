package com.muscat.backtest.domain.calculation;

import com.muscat.backtest.domain.dto.response.DailyValue;
import com.muscat.backtest.domain.dto.response.RelativeMetrics;
import com.muscat.backtest.domain.model.Deposit;
import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.TreeMap;
import org.jspecify.annotations.Nullable;

/**
 * 두 일별 가치에서 입금을 뺀 날마다 수익률로 베타 · 알파 · 상관계수 · 추적 오차 · 정보 비율을 내는 계산기
 */
public final class RelativeMetricsCalculator {

  // 이보다 작은 편차는 0 으로 봄
  private static final double FLAT = 1e-6;

  private RelativeMetricsCalculator() {
  }

  // 둘 다 가치가 있는 날만 견줌(그런 날이 사흘보다 적거나 지수가 움직이지 않았으면 null)
  public static @Nullable RelativeMetrics of(NavigableMap<LocalDate, Double> own, NavigableMap<LocalDate, Double> index) {
    List<LocalDate> dates = own.keySet().stream().filter(index::containsKey).toList();
    if (dates.size() < 3) {
      return null;
    }
    int n = dates.size() - 1;
    double[] mine = returns(own, index);
    double[] market = returns(index, own);
    double[] gap = new double[n];
    for (int i = 0; i < n; i++) {
      gap[i] = mine[i] - market[i];
    }
    double marketDeviation = Math.sqrt(covariance(market, market));
    double ownDeviation = Math.sqrt(covariance(mine, mine));
    if (marketDeviation < FLAT) {
      return null;
    }
    double beta = covariance(mine, market) / (marketDeviation * marketDeviation);
    double ownYear = mean(mine) * PerformanceCalculator.TRADING_DAYS;
    double marketYear = mean(market) * PerformanceCalculator.TRADING_DAYS;
    double riskFree = PerformanceCalculator.RISK_FREE_RATE;
    double trackingError = Math.sqrt(covariance(gap, gap) * PerformanceCalculator.TRADING_DAYS);
    return new RelativeMetrics(
      scaled(beta),
      scaled((ownYear - riskFree - beta * (marketYear - riskFree)) * 100),
      ownDeviation < FLAT ? null : scaled(covariance(mine, market) / (ownDeviation * marketDeviation)),
      scaled(trackingError * 100),
      trackingError < FLAT ? null : scaled((ownYear - marketYear) / trackingError));
  }

  // 날마다 (달러 가치 - 앞 날 뒤 입금) ÷ 앞 날 가치 를 곱한 지수(첫날 1, 입금은 넣은 날 환율로 바꾼 달러)
  public static NavigableMap<LocalDate, Double> growthUsd(List<DailyValue> values, List<Deposit> deposits) {
    NavigableMap<LocalDate, Double> depositByDate = new TreeMap<>();
    deposits.forEach(deposit -> depositByDate.merge(deposit.date(),
      deposit.krw().divide(deposit.fxRate(), MathContext.DECIMAL64).doubleValue(), Double::sum));
    NavigableMap<LocalDate, Double> growth = new TreeMap<>();
    double level = 1;
    double before = 0;
    @Nullable LocalDate last = null;
    for (DailyValue value : values) {
      double today = value.valueUsd().doubleValue();
      if (last != null && before > 0) {
        double in = depositByDate.subMap(last, false, value.date(), true).values().stream()
          .mapToDouble(Double::doubleValue).sum();
        level *= (today - in) / before;
      }
      growth.put(value.date(), level);
      before = today;
      last = value.date();
    }
    return growth;
  }

  // 달러 지수 × 그날 환율 ÷ 첫날 환율(환율은 일별 원화 가치 ÷ 달러 가치, 가치가 0 인 날은 뺌)
  public static NavigableMap<LocalDate, Double> growthKrw(List<DailyValue> values, List<Deposit> deposits) {
    NavigableMap<LocalDate, Double> usd = growthUsd(values, deposits);
    NavigableMap<LocalDate, Double> krw = new TreeMap<>();
    double firstFx = 0;
    for (DailyValue value : values) {
      if (value.valueUsd().signum() <= 0) {
        continue;
      }
      double fx = value.valueKrw().doubleValue() / value.valueUsd().doubleValue();
      firstFx = firstFx == 0 ? fx : firstFx;
      krw.put(value.date(), usd.getOrDefault(value.date(), 1.0) * fx / firstFx);
    }
    return krw;
  }

  // other 에도 있는 날끼리 이은 수익률
  private static double[] returns(NavigableMap<LocalDate, Double> growth, NavigableMap<LocalDate, Double> other) {
    List<Double> levels = growth.entrySet().stream()
      .filter(entry -> other.containsKey(entry.getKey()))
      .map(Map.Entry::getValue)
      .toList();
    double[] returns = new double[levels.size() - 1];
    for (int i = 1; i < levels.size(); i++) {
      returns[i - 1] = levels.get(i) / levels.get(i - 1) - 1;
    }
    return returns;
  }

  // 표본 공분산
  private static double covariance(double[] a, double[] b) {
    double meanA = mean(a);
    double meanB = mean(b);
    double sum = 0;
    for (int i = 0; i < a.length; i++) {
      sum += (a[i] - meanA) * (b[i] - meanB);
    }
    return sum / (a.length - 1);
  }

  private static double mean(double[] values) {
    double sum = 0;
    for (double value : values) {
      sum += value;
    }
    return sum / values.length;
  }

  private static @Nullable BigDecimal scaled(double value) {
    return Double.isFinite(value) ? BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP) : null;
  }
}
