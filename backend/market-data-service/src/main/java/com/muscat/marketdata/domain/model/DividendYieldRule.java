package com.muscat.marketdata.domain.model;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;

// 배당수익률 계산 기준(한 번에 종가의 specialRatio 를 넘는 배당은 빼고 수익률이 maxRatio 를 넘으면 비움)
public record DividendYieldRule(LocalDate today, BigDecimal specialRatio, BigDecimal maxRatio) {

  // 배당 주기를 볼 기간(AI 대화 카드와 같음)
  private static final int LOOKBACK_YEARS = 3;

  // 이 날 뒤의 배당으로 주기와 1년 치를 계산
  public LocalDate from() {
    return today.minusYears(LOOKBACK_YEARS);
  }

  // 1년 배당 합 ÷ 최신 종가 × 100, 소수 둘째 자리(둘 중 하나가 없거나 종가가 0 이하거나 상한을 넘으면 null)
  public BigDecimal percent(BigDecimal yearly, BigDecimal latestClose) {
    if (yearly == null || latestClose == null || latestClose.signum() <= 0
      || yearly.compareTo(latestClose.multiply(maxRatio)) > 0) {
      return null;
    }
    return yearly.multiply(BigDecimal.valueOf(100)).divide(latestClose, 2, RoundingMode.HALF_UP);
  }
}
