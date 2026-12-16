package com.muscat.backtest.domain.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.util.List;

@Schema(description = "이동평균 교차 기간 민감도 격자(짧은 기간 행 × 긴 기간 열)")
public record MaSensitivityResponse(
  @Schema(description = "짧은 기간 후보(오름차순, 겹친 값은 하나)", example = "[10, 20, 30]")
  List<Integer> shortWindows,
  @Schema(description = "긴 기간 후보(오름차순)", example = "[50, 60, 120]")
  List<Integer> longWindows,
  @Schema(description = "칸(짧은 기간 순, 같으면 긴 기간 순), 짧은 기간 ≥ 긴 기간인 칸은 지표 없음")
  List<Cell> cells,
  @Schema(description = "요청 설정의 기간 칸 순위(격자에 없으면 null)", example = "3")
  Integer selectedRank
) {

  @Schema(description = "격자 칸 하나")
  public record Cell(
    @Schema(description = "짧은 기간", example = "20")
    int shortWindow,
    @Schema(description = "긴 기간", example = "60")
    int longWindow,
    @Schema(description = "실행한 칸(짧은 기간 < 긴 기간)", example = "true")
    boolean available,
    @Schema(description = "총 수익률(%)", example = "42.17")
    BigDecimal totalReturnPercent,
    @Schema(description = "연평균 수익률(%, 원화)", example = "12.40")
    BigDecimal cagr,
    @Schema(description = "최대 낙폭(%, 원화)", example = "-23.85")
    BigDecimal mdd,
    @Schema(description = "샤프 비율(원화)", example = "0.62")
    BigDecimal sharpe,
    @Schema(description = "끝난 사이클 수", example = "7")
    Integer cycles,
    @Schema(description = "총 수익률 순위(1 이 가장 높음, 같으면 같은 순위, 실행하지 않은 칸은 null)", example = "1")
    Integer rank,
    @Schema(description = "요청 설정의 기간 칸", example = "false")
    boolean selected
  ) {
  }
}
