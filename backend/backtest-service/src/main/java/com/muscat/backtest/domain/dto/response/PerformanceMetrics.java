package com.muscat.backtest.domain.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

@Schema(description = "기간 수익 · 위험 지표(퍼센트는 소수 둘째 자리, 낼 수 없으면 없음)")
public record PerformanceMetrics(
  @Schema(description = "연평균 수익률(%), 1년 미만이거나 원금을 모두 잃으면 없음", example = "14.86")
  BigDecimal cagr,
  @Schema(description = "최대 낙폭(%), 0 이하", example = "-33.52")
  BigDecimal mdd,
  @Schema(description = "최대 낙폭의 고점 날짜", example = "2020-02-19")
  LocalDate mddPeakDate,
  @Schema(description = "최대 낙폭의 저점 날짜", example = "2020-03-23")
  LocalDate mddTroughDate,
  @Schema(description = "고점 가치로 돌아온 날, 아직이면 없음", example = "2020-08-10")
  LocalDate mddRecoveryDate,
  @Schema(description = "연 변동성(%)", example = "31.20")
  BigDecimal volatility,
  @Schema(description = "샤프 비율(무위험 수익률 연 3%)", example = "0.62")
  BigDecimal sharpe,
  @Schema(description = "소르티노 비율(내린 날만의 편차, 무위험 수익률 연 3%), 내린 날이 없으면 없음", example = "0.91")
  BigDecimal sortino,
  @Schema(description = "칼마 비율(연평균 수익률 ÷ 최대 낙폭 크기), 연평균 수익률이나 낙폭이 없으면 없음", example = "0.44")
  BigDecimal calmar,
  @Schema(description = "가장 긴 낙폭 기간(고점에서 그 가치로 돌아올 때까지 달력 일수, 아직이면 마지막 날까지)", example = "173")
  Integer longestDrawdownDays,
  @Schema(description = "달마다 수익률(달 마지막 지수 ÷ 앞 달 마지막 지수, 첫 달은 첫 점 대비)")
  List<PeriodReturn> monthlyReturns,
  @Schema(description = "가장 나빴던 달")
  PeriodReturn worstMonth,
  @Schema(description = "가장 나빴던 해(첫 해 · 마지막 해는 있는 날까지)")
  PeriodReturn worstYear
) {

  public static PerformanceMetrics empty() {
    return new PerformanceMetrics(null, null, null, null, null, null, null, null, null, null, List.of(), null, null);
  }

  @Schema(description = "기간 수익률")
  public record PeriodReturn(
    @Schema(description = "기간(달은 2024-03, 해는 2024)", example = "2024-03")
    String period,
    @Schema(description = "수익률(%)", example = "-4.27")
    BigDecimal returnPercent
  ) {
  }
}
