package com.muscat.backtest.domain.calculation;

import com.muscat.backtest.common.enums.response.BacktestResponse;
import com.muscat.backtest.common.exception.BacktestException;
import com.muscat.backtest.domain.dto.response.PerformanceMetrics;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.Year;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import org.jspecify.annotations.Nullable;

// 일별 가치 지수로 연평균 수익률 · 최대 낙폭 · 변동성 · 샤프 · 소르티노 · 칼마 · 낙폭 기간 · 기간 수익률을 내는 계산기
public final class PerformanceCalculator {

  // 샤프 비율의 무위험 수익률(연)
  public static final double RISK_FREE_RATE = 0.03;
  // 연환산 거래일 수
  public static final int TRADING_DAYS = 252;
  private static final double DAYS_PER_YEAR = 365.25;
  // 반올림하면 0.00% 인 크기(샤프 · 낙폭 날짜를 내지 않는 기준)
  private static final double ROUNDS_TO_ZERO = 0.00005;
  // 요청 시작 뒤 첫 거래일을 찾는 일수
  private static final int FIRST_TRADE_DAYS = 7;
  // 롤링 수익률 창 길이(년)
  private static final int[] ROLLING_YEARS = {1, 3, 5};

  private PerformanceCalculator() {
  }

  // 일별 지수(원금 1 기준, 첫 점 매수일 · 마지막 점 평가일)의 수익 · 위험 지표
  public static PerformanceMetrics compute(List<LocalDate> dates, List<Double> index, LocalDate requestStart) {
    if (dates.size() != index.size()) {
      throw new BacktestException(BacktestResponse.PERFORMANCE_CALCULATION_ERROR);
    }
    if (index.size() < 2) {
      return PerformanceMetrics.empty();
    }

    Drawdown drawdown = drawdown(dates, index);
    double[] returns = dailyReturns(index);
    @Nullable Double volatility = volatility(returns);
    @Nullable Double sharpe = volatility == null || volatility < ROUNDS_TO_ZERO
      ? null
      : (mean(returns) * TRADING_DAYS - RISK_FREE_RATE) / volatility;

    @Nullable Double cagr = cagr(dates, index, requestStart);
    @Nullable Double calmar = cagr == null || drawdown.mdd() > -ROUNDS_TO_ZERO ? null : cagr / -drawdown.mdd();
    List<PerformanceMetrics.PeriodReturn> months = periodReturns(dates, index, YearMonth::from);
    List<PerformanceMetrics.PeriodReturn> years = periodReturns(dates, index, date -> Year.of(date.getYear()));

    return new PerformanceMetrics(
      percent(cagr),
      percent(drawdown.mdd()),
      drawdown.peak(),
      drawdown.trough(),
      drawdown.recovery(),
      percent(volatility),
      ratio(sharpe),
      ratio(sortino(returns)),
      ratio(calmar),
      longestDrawdownDays(dates, index),
      months,
      worst(months),
      worst(years),
      rollingReturns(dates, index));
  }

  // 지수의 날마다 전고점 대비 낙폭(%)
  public static List<BigDecimal> drawdownPercents(List<Double> index) {
    List<BigDecimal> result = new ArrayList<>();
    double peak = Double.NEGATIVE_INFINITY;
    for (double value : index) {
      peak = Math.max(peak, value);
      result.add(percent(value / peak - 1));
    }
    return result;
  }

  // 원금 1 대비 마지막 지수의 연환산, 요청 시작(첫 점이 7일 넘게 늦으면 첫 점) ~ 평가일이 1년 이상일 때만
  private static @Nullable Double cagr(List<LocalDate> dates, List<Double> index, LocalDate requestStart) {
    LocalDate first = dates.getFirst();
    LocalDate last = dates.getLast();
    LocalDate from = first.isAfter(requestStart.plusDays(FIRST_TRADE_DAYS)) ? first : requestStart;
    long days = ChronoUnit.DAYS.between(first, last);
    double growth = index.getLast();
    if (from.plusYears(1).isAfter(last.plusDays(1)) || days <= 0 || growth <= 0) {
      return null;
    }
    return Math.pow(growth, DAYS_PER_YEAR / days) - 1;
  }

  // 연평균 수익률(%)의 마지막 날 가치를 before 에서 after 로 바꾼 연평균 수익률(%), 연평균 수익률이 없거나 남은 돈이 없으면 null
  public static @Nullable BigDecimal cagrAfter(@Nullable BigDecimal cagr, LocalDate first, LocalDate last,
                                               BigDecimal after, BigDecimal before) {
    long days = ChronoUnit.DAYS.between(first, last);
    if (cagr == null || days <= 0 || after.signum() <= 0 || before.signum() <= 0) {
      return null;
    }
    double kept = Math.pow(after.doubleValue() / before.doubleValue(), DAYS_PER_YEAR / days);
    return percent((1 + cagr.doubleValue() / 100) * kept - 1);
  }

  // 전고점 대비 가장 깊은 하락과 하락의 고점 · 저점 · 고점 가치로 돌아온 날
  private static Drawdown drawdown(List<LocalDate> dates, List<Double> index) {
    int peak = 0;
    int worstPeak = -1;
    int worstTrough = -1;
    double worst = 0;
    for (int i = 1; i < index.size(); i++) {
      if (index.get(i) >= index.get(peak)) {
        peak = i;
      }
      double fall = index.get(i) / index.get(peak) - 1;
      if (fall < worst) {
        worst = fall;
        worstPeak = peak;
        worstTrough = i;
      }
    }
    if (worstTrough < 0 || worst > -ROUNDS_TO_ZERO) {
      return new Drawdown(0.0, null, null, null);
    }
    @Nullable LocalDate recovery = null;
    for (int i = worstTrough + 1; i < index.size(); i++) {
      if (index.get(i) >= index.get(worstPeak)) {
        recovery = dates.get(i);
        break;
      }
    }
    return new Drawdown(worst, dates.get(worstPeak), dates.get(worstTrough), recovery);
  }

  // 연 초과 수익 ÷ 내린 날만의 편차(오른 날은 0 으로 센 제곱 평균의 제곱근 × √252), 내린 날이 없으면 없음
  private static @Nullable Double sortino(double[] returns) {
    double downside = 0;
    for (double r : returns) {
      double down = Math.min(r, 0);
      downside += down * down;
    }
    double deviation = Math.sqrt(downside / returns.length) * Math.sqrt(TRADING_DAYS);

    if (deviation < ROUNDS_TO_ZERO) {
      return null;
    }
    return (mean(returns) * TRADING_DAYS - RISK_FREE_RATE) / deviation;
  }

  // 고점에서 그 가치로 돌아올 때까지(아직이면 마지막 날까지) 가장 긴 달력 일수
  private static int longestDrawdownDays(List<LocalDate> dates, List<Double> index) {
    long longest = 0;
    int peak = 0;
    for (int i = 1; i < index.size(); i++) {
      if (index.get(i) < index.get(peak)) {
        continue;
      }
      if (i > peak + 1) {
        longest = Math.max(longest, ChronoUnit.DAYS.between(dates.get(peak), dates.get(i)));
      }
      peak = i;
    }
    if (index.getLast() < index.get(peak)) {
      longest = Math.max(longest, ChronoUnit.DAYS.between(dates.get(peak), dates.getLast()));
    }
    return Math.toIntExact(longest);
  }

  // 기간마다 마지막 지수 ÷ 앞 기간 마지막 지수(첫 기간은 첫 점)
  private static List<PerformanceMetrics.PeriodReturn> periodReturns(List<LocalDate> dates, List<Double> index,
                                                                     Function<LocalDate, Object> periodOf) {
    Map<Object, Double> lastByPeriod = new LinkedHashMap<>();
    for (int i = 0; i < dates.size(); i++) {
      lastByPeriod.put(periodOf.apply(dates.get(i)), index.get(i));
    }
    List<PerformanceMetrics.PeriodReturn> result = new ArrayList<>();
    double previous = index.getFirst();
    for (Map.Entry<Object, Double> entry : lastByPeriod.entrySet()) {
      BigDecimal value = percent(entry.getValue() / previous - 1);
      if (value != null) {
        result.add(new PerformanceMetrics.PeriodReturn(entry.getKey().toString(), value));
      }
      previous = entry.getValue();
    }
    return result;
  }

  // 창 길이마다 끝날 지수 ÷ 창 길이 전 마지막 지수의 연환산 수익률 분포(창이 하나도 없으면 뺌)
  static List<PerformanceMetrics.RollingReturn> rollingReturns(List<LocalDate> dates, List<Double> index) {
    List<PerformanceMetrics.RollingReturn> result = new ArrayList<>();
    for (int years : ROLLING_YEARS) {
      List<Double> returns = new ArrayList<>();
      int start = -1;

      for (int end = 0; end < dates.size(); end++) {
        LocalDate from = dates.get(end).minusYears(years);
        while (start + 1 < dates.size() && !dates.get(start + 1).isAfter(from)) {
          start++;
        }

        if (start >= 0) {
          double r = Math.pow(index.get(end) / index.get(start), 1.0 / years) - 1;
          if (Double.isFinite(r)){
            returns.add(r);
          }
        }
      }
      if (!returns.isEmpty()) {
        result.add(distribution(years, returns));
      }
    }
    return result;
  }

  // 최저 · 가운데 · 최고 · 수익 난 창 비율
  private static PerformanceMetrics.RollingReturn distribution(int years, List<Double> returns) {
    List<Double> sorted = returns.stream().sorted().toList();
    int n = sorted.size();
    double median = n % 2 == 1 ? sorted.get(n / 2) : (sorted.get(n / 2 - 1) + sorted.get(n / 2)) / 2;
    long positive = sorted.stream().filter(r -> r > 0).count();
    return new PerformanceMetrics.RollingReturn(years, n, percent(sorted.getFirst()), percent(median),
      percent(sorted.getLast()), percent((double) positive / n));
  }

  private static PerformanceMetrics.@Nullable PeriodReturn worst(List<PerformanceMetrics.PeriodReturn> returns) {
    return returns.stream().min(Comparator.comparing(PerformanceMetrics.PeriodReturn::returnPercent)).orElse(null);
  }

  private static double[] dailyReturns(List<Double> index) {
    double[] returns = new double[index.size() - 1];
    for (int i = 1; i < index.size(); i++) {
      returns[i - 1] = index.get(i) / index.get(i - 1) - 1;
    }
    return returns;
  }

  // 표본 표준편차 × √252(수익률이 둘 이상일 때)
  private static @Nullable Double volatility(double[] returns) {
    if (returns.length < 2) {
      return null;
    }
    double mean = mean(returns);
    double sum = 0;
    for (double r : returns) {
      sum += (r - mean) * (r - mean);
    }
    return Math.sqrt(sum / (returns.length - 1)) * Math.sqrt(TRADING_DAYS);
  }

  private static double mean(double[] values) {
    double sum = 0;
    for (double v : values) {
      sum += v;
    }
    return sum / values.length;
  }

  // 소수 둘째 자리 퍼센트(0 으로 나눈 값은 없음)
  private static @Nullable BigDecimal percent(@Nullable Double value) {
    return value == null || !Double.isFinite(value) ? null : BigDecimal.valueOf(value * 100).setScale(2, RoundingMode.HALF_UP);
  }

  private static @Nullable BigDecimal ratio(@Nullable Double value) {
    return value == null || !Double.isFinite(value) ? null : BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP);
  }

  private record Drawdown(double mdd, @Nullable LocalDate peak, @Nullable LocalDate trough, @Nullable LocalDate recovery) {
  }
}
