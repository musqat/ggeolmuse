package com.muscat.backtest.domain.dto.request;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.muscat.backtest.common.constants.BacktestConstants.Money;
import com.muscat.backtest.common.constants.BacktestConstants.RequestLimit;
import com.muscat.backtest.common.enums.type.ComparisonType;
import com.muscat.backtest.common.enums.type.PeriodEnd;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import java.math.BigDecimal;
import java.time.LocalDate;
import lombok.Data;

@Schema(description = "비교 분석 기본 요청")
@Data
public abstract class BaseComparisonRequest implements HistorySource {

  @Schema(description = "백테스트 시작일", example = "2024-01-01", requiredMode = Schema.RequiredMode.REQUIRED)
  @NotNull(message = "시작일은 필수입니다")
  private LocalDate startDate;

  @Schema(description = "백테스트 종료일", example = "2024-09-18", requiredMode = Schema.RequiredMode.REQUIRED)
  @NotNull(message = "종료일은 필수입니다")
  private LocalDate endDate;

  @Schema(description = "투자 금액 (종목 비교는 종목마다, 전략 비교는 전략마다 원금: 단순 투자금 · 적립식 · 조건부 예산 · 이동평균 교차 · 밴드 원금)", example = "1000000.00", requiredMode = Schema.RequiredMode.REQUIRED)
  @NotNull(message = "투자금액은 필수입니다")
  @Positive(message = "투자금액은 0보다 커야 합니다")
  @DecimalMax(value = RequestLimit.AMOUNT_LIMIT, inclusive = false, message = "투자금액은 1조원 미만이어야 합니다")
  private BigDecimal investmentAmount;

  @Schema(description = "토큰의 subject 로 채움", accessMode = Schema.AccessMode.READ_ONLY)
  private String userId;

  @Schema(description = "설정을 가져온 곳(recommend 는 AI 추천, 직접 넣었으면 비움), 이력의 출처 칸에만 남기고 요청 JSON 에는 넣지 않음", example = "recommend")
  @Pattern(regexp = "recommend", message = "출처는 recommend 만 받습니다")
  @JsonProperty(access = JsonProperty.Access.WRITE_ONLY)
  private String source;

  @Schema(description = "매수 시 환율 (수동 설정 시, null이면 자동)", example = "1300.00")
  @DecimalMin(value = RequestLimit.MIN_FX_RATE, message = "매수 환율은 1 이상 100000 이하여야 합니다")
  @DecimalMax(value = RequestLimit.MAX_FX_RATE, message = "매수 환율은 1 이상 100000 이하여야 합니다")
  private BigDecimal purchaseFxRate;  // 매수 시 환율 (수동)

  @Schema(description = "현재 환율 (수동 설정 시, null이면 자동)", example = "1350.00")
  @DecimalMin(value = RequestLimit.MIN_FX_RATE, message = "현재 환율은 1 이상 100000 이하여야 합니다")
  @DecimalMax(value = RequestLimit.MAX_FX_RATE, message = "현재 환율은 1 이상 100000 이하여야 합니다")
  private BigDecimal currentFxRate;  // 현재 환율 (수동)

  @Schema(description = "배당금 재투자 여부 (null이면 끔)", example = "false")
  private Boolean reinvestDividends;

  @Schema(description = "매매 수수료율 (0.25% = 0.0025, null이면 0)", example = "0.0025")
  @DecimalMin(value = "0", message = "수수료율은 0 이상 1 미만이어야 합니다")
  @DecimalMax(value = "1", inclusive = false, message = "수수료율은 0 이상 1 미만이어야 합니다")
  private BigDecimal tradingFeeRate;

  @Schema(description = "슬리피지율 (0.1% = 0.001, 체결가를 매수는 비싸게 · 매도는 싸게, 배당 재투자는 빼고, 비우면 0)", example = "0.001")
  @DecimalMin(value = "0", message = "슬리피지율은 0 이상 0.01 이하여야 합니다")
  @DecimalMax(value = "0.01", message = "슬리피지율은 0 이상 0.01 이하여야 합니다")
  private BigDecimal slippageRate;

  @Schema(description = "배당 원천징수세율 (미국 원천징수 15% = 0.15, 비우면 0.15, 떼지 않으려면 0)", example = "0.15")
  @DecimalMin(value = "0", message = "배당 세율은 0 이상 1 미만이어야 합니다")
  @DecimalMax(value = "1", inclusive = false, message = "배당 세율은 0 이상 1 미만이어야 합니다")
  private BigDecimal dividendTaxRate;

  @Schema(description = "양도소득세 계산 · 납부 여부 (항목마다 결제된 해의 원화 실현 이익에서 연 250만원 공제 뒤 22% 를 다음 해 5월 1일 이후 첫 거래일에 판 돈에서 냄, 비우면 끔)", example = "true")
  private Boolean capitalGainsTax;

  @Schema(description = "기간이 끝나면 (HOLD 끝까지 보유, SELL_AT_END 항목마다 마지막 거래일 종가에 남은 주식 전량 매도, 비우면 HOLD)", example = "HOLD")
  private PeriodEnd periodEnd;

  public abstract ComparisonType getComparisonType();

  // 비우면 미국 원천징수 15%
  public BigDecimal getDividendTaxRate() {
    return dividendTaxRate != null ? dividendTaxRate : Money.DEFAULT_DIVIDEND_TAX_RATE;
  }
}
