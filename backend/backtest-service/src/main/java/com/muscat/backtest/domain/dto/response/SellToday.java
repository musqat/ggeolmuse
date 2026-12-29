package com.muscat.backtest.domain.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;

// 평가일에 모두 판다고 본 결과: 세금 · 비용까지 뺀 돈과 수익 분해 · 지수 결과
@Schema(description = "평가일에 모두 팔면 손에 쥐는 돈 (양도세 계산을 끄면 세금 0)")
public record SellToday(
  @Schema(description = "넣은 돈 (KRW)", example = "10000000")
  BigDecimal investedKrw,
  @Schema(description = "세금 · 비용을 뺀 돈 (KRW)", example = "16900000")
  BigDecimal amountKrw,
  @Schema(description = "넣은 돈 대비 세후 수익률 (%)", example = "69.00")
  BigDecimal returnPercent,
  @Schema(description = "세후 연평균 수익률 (%, 입금을 뺀 시간가중, 1년 미만이면 없음)", example = "11.07")
  BigDecimal cagr,
  @Schema(description = "달러 기준 연평균 수익률 (%, 모두 판 비용은 빼고 양도세는 빼지 않음, 1년 미만이면 없음)", example = "9.42")
  BigDecimal cagrUsd,
  @Schema(description = "수익 분해")
  ProfitBreakdown breakdown,
  @Schema(description = "모두 판 양도세 (요청에서 끄면 null)")
  CapitalGainsTax capitalGainsTax,
  @Schema(description = "지수 결과 (지수 시세를 못 받으면 null)")
  IndexComparison index,
  @Schema(description = "연말마다 공제를 채울 때와 아닐 때 비교 (양도세를 끄거나 기간이 2년이 안 되면 null)")
  YearEndComparison yearEnd
) {
}
