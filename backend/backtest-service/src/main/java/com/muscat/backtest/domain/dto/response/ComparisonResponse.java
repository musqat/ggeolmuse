package com.muscat.backtest.domain.dto.response;

import com.muscat.backtest.common.enums.type.ComparisonType;
import com.muscat.backtest.domain.model.ComparisonItem;
import com.muscat.backtest.domain.model.SkippedItem;
import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import lombok.Builder;
import lombok.Data;

@Schema(description = "비교 분석 결과")
@Data
@Builder
public class ComparisonResponse {

  @Schema(description = "비교 유형", example = "STRATEGIES")
  private ComparisonType comparisonType;
  @Schema(description = "비교 시작일", example = "2024-01-01")
  private LocalDate startDate;
  @Schema(description = "비교 종료일", example = "2024-09-18")
  private LocalDate endDate;
  @Schema(description = "요청 투자 금액 (종목 비교는 종목마다, 전략 비교는 전략마다 원금)", example = "1000000.00")
  private BigDecimal investmentAmount;

  // 비교 결과 리스트
  @Schema(description = "비교 항목 목록 (수익률 순, 투자금 0 인 매수 0회 항목은 순위 없이 끝에 두고 최고 · 최저 · 평균 · 중간값에서 뺌)")
  private List<ComparisonItem> items;

  @Schema(description = "계산하지 못해 비교에서 빠진 종목 · 전략과 이유")
  private List<SkippedItem> skipped;

  // 순위 정보
  @Schema(description = "최고 수익률 항목")
  private ComparisonItem bestPerformer;      // 최고 수익률
  @Schema(description = "최저 수익률 항목")
  private ComparisonItem worstPerformer;     // 최저 수익률

  // 전체 통계
  @Schema(description = "평균 수익률", example = "15.25")
  private BigDecimal averageReturn;          // 평균 수익률
  @Schema(description = "중간값 수익률", example = "12.80")
  private BigDecimal medianReturn;           // 중간값 수익률

}
