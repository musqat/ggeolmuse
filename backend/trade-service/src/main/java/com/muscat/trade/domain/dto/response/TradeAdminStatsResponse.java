package com.muscat.trade.domain.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

// 관리자 거래 통계(기간 체결 수와 많이 거래한 종목)
@Schema(description = "관리자 거래 통계")
public record TradeAdminStatsResponse(
  @Schema(description = "최근 며칠(오늘 포함, 한국 날짜)", example = "90") int days,
  @Schema(description = "기간 체결 수(완료만)", example = "312") long trades,
  @Schema(description = "많이 거래한 종목, 체결 수 순") List<Ranked> symbols
) {

  @Schema(description = "순위 한 줄")
  public record Ranked(
    @Schema(description = "종목 코드", example = "AAPL") String key,
    @Schema(description = "체결 수", example = "88") long count
  ) {
  }
}
