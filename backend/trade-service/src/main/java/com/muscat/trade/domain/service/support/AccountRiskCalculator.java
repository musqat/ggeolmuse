package com.muscat.trade.domain.service.support;

import com.muscat.trade.domain.dto.response.ProfitFlowResponse.ProfitPoint;
import com.muscat.trade.domain.dto.response.ProfitFlowResponse.Risk;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * 계좌 달러 수익 흐름을 시간가중 수익 지수로 바꿔 백테스트와 같은 정의의 낙폭 · 변동성 · 샤프를 내는 계산기
 */
public final class AccountRiskCalculator {

  // 지표를 내는 최소 점 수
  static final int MIN_POINTS = 30;
  // 무위험 수익률(연, 백테스트와 같은 값)
  static final double RISK_FREE_RATE = 0.03;
  // 1년 거래일 수
  static final int TRADING_DAYS = 252;
  // 반올림하면 0.00% 인 크기
  private static final double ROUNDS_TO_ZERO = 0.00005;

  private AccountRiskCalculator() {
  }

  // 점이 30개보다 적으면 null
  public static @Nullable Risk of(List<ProfitPoint> points) {
    if (points.size() < MIN_POINTS) {
      return null;
    }
    double[] returns = dailyReturns(points);
    double[] index = new double[points.size()];
    index[0] = 1;
    for (int i = 1; i < index.length; i++) {
      index[i] = index[i - 1] * (1 + returns[i - 1]);
    }

    int peak = 0;
    int worstPeak = -1;
    int worstTrough = -1;
    double worst = 0;
    for (int i = 1; i < index.length; i++) {
      if (index[i] >= index[peak]) {
        peak = i;
      }
      double fall = index[i] / index[peak] - 1;
      if (fall < worst) {
        worst = fall;
        worstPeak = peak;
        worstTrough = i;
      }
    }
    boolean fell = worstTrough >= 0 && worst <= -ROUNDS_TO_ZERO;
    LocalDate recovery = null;
    if (fell) {
      for (int i = worstTrough + 1; i < index.length; i++) {
        if (index[i] >= index[worstPeak]) {
          recovery = points.get(i).date();
          break;
        }
      }
    }

    Double volatility = volatility(returns);
    Double sharpe = volatility == null || volatility < ROUNDS_TO_ZERO
      ? null
      : (mean(returns) * TRADING_DAYS - RISK_FREE_RATE) / volatility;
    return new Risk(percent(index[index.length - 1] - 1), percent(fell ? worst : 0),
      fell ? points.get(worstPeak).date() : null, fell ? points.get(worstTrough).date() : null, recovery,
      volatility == null ? null : percent(volatility), sharpe == null ? null : ratio(sharpe));
  }

  // 날마다 (오늘 달러 수익 − 어제 달러 수익) ÷ (어제 원금 + 어제 평가손익 + 오늘 늘어난 원금), 나눌 몫이 0 이하면 0
  static double[] dailyReturns(List<ProfitPoint> points) {
    double[] returns = new double[points.size() - 1];
    for (int i = 1; i < points.size(); i++) {
      ProfitPoint before = points.get(i - 1);
      ProfitPoint today = points.get(i);
      BigDecimal added = today.investedUsd().subtract(before.investedUsd()).max(BigDecimal.ZERO);
      BigDecimal base = before.investedUsd().add(before.unrealizedUsd()).add(added);
      if (base.signum() <= 0) {
        continue;
      }
      returns[i - 1] = today.profitUsd().subtract(before.profitUsd()).doubleValue() / base.doubleValue();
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

  private static BigDecimal percent(double value) {
    return BigDecimal.valueOf(value * 100).setScale(2, RoundingMode.HALF_UP);
  }

  private static BigDecimal ratio(double value) {
    return BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP);
  }
}
