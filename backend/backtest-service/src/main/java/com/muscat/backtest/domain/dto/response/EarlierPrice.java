package com.muscat.backtest.domain.dto.response;

import com.muscat.backtest.domain.model.RunOptions;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDate;
import java.util.List;

// 종료일에 일봉이 없어 그 전 종가로 계산한 종목과 그 종가의 날짜
@Schema(description = "종료일 전 종가로 계산한 종목")
public record EarlierPrice(
  @Schema(description = "종목 코드", example = "AAPL")
  String symbol,
  @Schema(description = "계산에 쓴 종가의 날짜", example = "2024-06-28")
  LocalDate date
) {

  // 쓴 종가의 날짜가 지난 평가일보다 앞이면 그 종목 하나, 아니거나 오늘 평가하면 빈 목록
  public static List<EarlierPrice> of(String symbol, LocalDate priceDate, RunOptions options) {
    return !options.valuedToday() && priceDate.isBefore(options.valuationDate())
      ? List.of(new EarlierPrice(symbol, priceDate))
      : List.of();
  }
}
