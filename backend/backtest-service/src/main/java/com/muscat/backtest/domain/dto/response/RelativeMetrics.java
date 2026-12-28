package com.muscat.backtest.domain.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;

// 날마다 수익률로 본 지수와의 관계
@Schema(description = "지수와의 관계 (날마다 수익률 기준, 낼 수 없으면 없음)")
public record RelativeMetrics(
  @Schema(description = "베타 (지수가 1% 움직일 때 같은 쪽으로 움직인 %)", example = "1.12")
  BigDecimal beta,
  @Schema(description = "알파 (연 %, 베타만큼의 지수 수익을 뺀 초과 수익, 무위험 수익률 연 3%)", example = "2.40")
  BigDecimal alpha,
  @Schema(description = "상관계수 (-1 ~ 1)", example = "0.84")
  BigDecimal correlation,
  @Schema(description = "추적 오차 (연 %, 지수와 다르게 움직인 폭)", example = "9.10")
  BigDecimal trackingError,
  @Schema(description = "정보 비율 (지수보다 더 번 연 수익 ÷ 추적 오차)", example = "0.42")
  BigDecimal informationRatio
) {
}
