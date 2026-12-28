package com.muscat.backtest.domain.model;

import com.muscat.backtest.common.exception.BacktestException;
import io.swagger.v3.oas.annotations.media.Schema;
import org.jspecify.annotations.Nullable;

/**
 * 계산하지 못해 비교에서 빠진 항목과 이유
 */
@Schema(description = "비교에서 빠진 항목")
public record SkippedItem(
  @Schema(description = "종목 코드 · 전략 이름", example = "NEWCO") String name,
  @Schema(description = "오류 코드 (정해진 오류가 아니면 null)", example = "STOCK_DATA_NOT_FOUND") @Nullable String code,
  @Schema(description = "오류 문구 (정해진 오류가 아니면 null)", example = "주가 데이터를 찾을 수 없습니다.") @Nullable String message) {

  public static SkippedItem of(String name, Exception cause) {
    return cause instanceof BacktestException known
      ? new SkippedItem(name, known.getCode().name(), known.getCode().getMessage())
      : new SkippedItem(name, null, null);
  }
}
