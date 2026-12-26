package com.muscat.backtest.domain.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;

@Schema(description = "그냥 들고 있었다면(요청 시작 뒤 첫 거래일 종가에 사서 평가일까지, 달러, 세후 배당 포함 · 수수료 제외)")
public record Benchmark(
  @Schema(description = "보유 총 수익률(%)", example = "84.20")
  BigDecimal totalReturnPercent,
  @Schema(description = "보유 연평균 수익률(%), 1년 미만이면 없음", example = "13.05")
  BigDecimal cagr,
  @Schema(description = "보유 최대 낙폭(%), 0 이하", example = "-33.92")
  BigDecimal mdd,
  @Schema(description = "전략 연평균 수익률(달러) − 보유 연평균 수익률, 둘 중 하나가 없으면 없음", example = "-2.41")
  BigDecimal excessCagr,
  @Schema(description = "시장 노출(주식을 든 거래일 ÷ 첫 거래일부터 평가일까지 거래일, %)", example = "63.50")
  BigDecimal exposurePercent
) {
}
