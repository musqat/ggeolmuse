package com.muscat.backtest.domain.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

// 관리자 백테스트 통계(기간 실행 수와 순위 셋)
@Schema(description = "관리자 백테스트 통계")
public record BacktestStatsResponse(
  @Schema(description = "최근 며칠(오늘 포함, 한국 날짜)", example = "90") int days,
  @Schema(description = "기간 실행 수(로그인 실행만)", example = "144") long runs,
  @Schema(description = "많이 돌린 종목, 실행 하나에 같은 종목은 한 번") List<Ranked> symbols,
  @Schema(description = "많이 돌린 모드, 모드가 빈 옛 기록은 뺌") List<Ranked> modes,
  @Schema(description = "모드별 많이 돌린 종목") List<ModeSymbol> modeSymbols
) {

  @Schema(description = "순위 한 줄")
  public record Ranked(
    @Schema(description = "종목 코드 또는 모드", example = "AAPL") String key,
    @Schema(description = "실행 수", example = "41") long count
  ) {
  }

  @Schema(description = "모드 · 종목 순위 한 줄")
  public record ModeSymbol(
    @Schema(description = "모드", example = "DCA") String mode,
    @Schema(description = "종목 코드", example = "AAPL") String symbol,
    @Schema(description = "실행 수", example = "18") long count
  ) {
  }
}
