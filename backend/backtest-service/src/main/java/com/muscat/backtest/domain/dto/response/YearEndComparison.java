package com.muscat.backtest.domain.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;

// 연말마다 공제를 채운 실행과 채우지 않은 실행을 평가일에 모두 팔아 견준 결과
@Schema(description = "연말마다 양도세 공제를 채울 때와 아닐 때 비교 (둘 다 평가일에 모두 팖)")
public record YearEndComparison(
  @Schema(description = "공제를 채우지 않고 끝에 한 번에 판 결과")
  Outcome without,
  @Schema(description = "연말마다 공제만큼 팔았다가 다시 사고 끝에 판 결과")
  Outcome with,
  @Schema(description = "공제를 채워 더 남는 돈 (손에 쥐는 돈의 차, 덜 남으면 음수, KRW)", example = "1610000")
  BigDecimal gainKrw
) {

  public static YearEndComparison of(Outcome without, Outcome with) {
    return new YearEndComparison(without, with, with.amountKrw().subtract(without.amountKrw()));
  }

  @Schema(description = "한쪽 결과")
  public record Outcome(
    @Schema(description = "양도세 (KRW)", example = "2376000")
    BigDecimal taxKrw,
    @Schema(description = "매매 비용 (수수료 + 슬리피지, KRW)", example = "118000")
    BigDecimal costKrw,
    @Schema(description = "손에 쥐는 돈 (KRW)", example = "31500000")
    BigDecimal amountKrw
  ) {
  }
}
