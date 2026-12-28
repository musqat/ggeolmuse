package com.muscat.backtest.domain.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;

// 넣은 돈에서 손에 쥐는 돈까지의 차이를 주가 · 배당 · 환율 · 매매 비용 · 양도세로 나눈 값
@Schema(description = "수익 분해 (주가 + 배당 + 환율 - 매매 비용 - 양도세 = 손에 쥐는 돈 - 넣은 돈)")
public record ProfitBreakdown(
  @Schema(description = "주가가 바뀐 몫 (체결 전 시세 기준, 평가일 환율, KRW)", example = "5200000")
  BigDecimal priceKrw,
  @Schema(description = "배당세를 뺀 배당 (평가일 환율, KRW)", example = "310000")
  BigDecimal dividendKrw,
  @Schema(description = "환율이 바뀐 몫 (KRW)", example = "900000")
  BigDecimal fxKrw,
  @Schema(description = "매매 비용 (수수료 + 슬리피지, 평가일 환율, KRW)", example = "76000")
  BigDecimal costKrw,
  @Schema(description = "양도세 (KRW)", example = "842000")
  BigDecimal taxKrw
) {
}
