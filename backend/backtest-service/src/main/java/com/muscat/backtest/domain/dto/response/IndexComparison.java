package com.muscat.backtest.domain.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;

// 같은 날 같은 돈을 같은 조건으로 지수에 넣고 모두 판 결과
@Schema(description = "지수 결과 (같은 날 같은 돈 · 환율 · 배당 · 비용 · 세금으로 S&P 500 ETF 를 산 결과)")
public record IndexComparison(
  @Schema(description = "지수로 쓴 종목", example = "SPY")
  String symbol,
  @Schema(description = "모두 팔면 손에 쥐는 돈 (KRW)", example = "15100000")
  BigDecimal amountKrw,
  @Schema(description = "넣은 돈 대비 세후 수익률 (%)", example = "51.00")
  BigDecimal returnPercent,
  @Schema(description = "세후 연평균 수익률 (%, 1년 미만이면 없음)", example = "8.60")
  BigDecimal cagr,
  @Schema(description = "원화 기준 수익 · 위험 지표")
  PerformanceMetrics metricsKrw,
  @Schema(description = "달러 기준 수익 · 위험 지표")
  PerformanceMetrics metricsUsd,
  @Schema(description = "원화 기준 지수와의 관계 (1년 미만이면 없음)")
  RelativeMetrics relativeKrw,
  @Schema(description = "달러 기준 지수와의 관계 (1년 미만이면 없음)")
  RelativeMetrics relativeUsd
) {
}
