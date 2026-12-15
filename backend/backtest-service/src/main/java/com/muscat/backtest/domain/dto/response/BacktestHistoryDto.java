package com.muscat.backtest.domain.dto.response;

import com.muscat.backtest.common.enums.type.BacktestMode;
import com.muscat.backtest.common.enums.type.BacktestType;
import com.muscat.backtest.domain.entity.BacktestHistory;
import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Schema(description = "백테스트 히스토리 응답")
public record BacktestHistoryDto(
  @Schema(description = "백테스트 ID", example = "1")
  Long id,

  @Schema(description = "사용자 ID (이메일)", example = "user@example.com")
  String userId,

  @Schema(description = "백테스트 타입", example = "STRATEGY_SIMULATION")
  BacktestType backtestType,

  @Schema(description = "백테스트 모드(모드를 남기기 전 이력은 null)", example = "DCA")
  BacktestMode backtestMode,

  @Schema(description = "요청 파라미터 (JSON 문자열)")
  String requestParams,

  @Schema(description = "환율 설정 모드", example = "auto")
  String fxRateMode,

  @Schema(description = "실행 일시", example = "2025-10-14T10:30:00")
  LocalDateTime createdAt,

  @Schema(description = "총 수익률(%, 결과를 남기기 전 이력은 null, 비교는 가장 좋은 항목)", example = "42.17")
  BigDecimal totalReturnPercent,

  @Schema(description = "최종 자산(원)", example = "14217000.00")
  BigDecimal finalAssetKrw,

  @Schema(description = "연평균 수익률(%, 원화 기준)", example = "12.40")
  BigDecimal cagr,

  @Schema(description = "최대 낙폭(%, 원화 기준)", example = "-23.85")
  BigDecimal mdd,

  @Schema(description = "설정을 가져온 곳(recommend 는 AI 추천, 직접 넣었으면 null)", example = "recommend")
  String source
) {
  public static BacktestHistoryDto from(BacktestHistory history) {
    return new BacktestHistoryDto(
      history.getId(),
      history.getUserId(),
      history.getBacktestType(),
      history.getBacktestMode(),
      history.getRequestParams(),
      history.getFxRateMode(),
      history.getCreatedAt(),
      history.getTotalReturnPercent(),
      history.getFinalAssetKrw(),
      history.getCagr(),
      history.getMdd(),
      history.getSource()
    );
  }
}
