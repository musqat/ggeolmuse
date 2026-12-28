package com.muscat.trade.domain.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

@Schema(description = "계좌 수익 흐름(거래일마다 원화 수익)")
public record ProfitFlowResponse(
  @Schema(description = "기간 안 거래일마다 원화 수익(오래된 날짜부터)")
  List<ProfitPoint> points,

  @Schema(description = "기간 안 수익이 가장 컸던 날(같으면 먼저 나온 날, 점이 없으면 null)")
  ProfitPoint best,

  @Schema(description = "기간 안 수익이 가장 작았던 날(같으면 먼저 나온 날, 점이 없으면 null)")
  ProfitPoint worst,

  @Schema(description = "마지막 거래일 원화 수익(점이 없으면 0)", example = "1250000")
  BigDecimal currentProfitKrw,

  @Schema(description = "기간 안 시간가중 수익 지수의 위험 지표(점이 30개보다 적으면 null)")
  Risk risk
) {

  @Schema(description = "추가 매수를 뺀 달러 시간가중 수익 지수의 수익률 · 낙폭 · 변동성 · 샤프(백테스트와 같은 정의)")
  public record Risk(
    @Schema(description = "시간가중 수익률(%)", example = "12.40")
    BigDecimal timeWeightedReturnPercent,

    @Schema(description = "최대 낙폭(%), 0 이하", example = "-18.75")
    BigDecimal mdd,

    @Schema(description = "최대 낙폭의 고점 날짜", example = "2024-07-10")
    LocalDate mddPeakDate,

    @Schema(description = "최대 낙폭의 저점 날짜", example = "2024-08-05")
    LocalDate mddTroughDate,

    @Schema(description = "고점 지수로 돌아온 날, 아직이면 null", example = "2024-10-21")
    LocalDate mddRecoveryDate,

    @Schema(description = "연 변동성(%)", example = "21.30")
    BigDecimal volatility,

    @Schema(description = "샤프 비율(무위험 수익률 연 3%), 변동성이 0 이면 null", example = "0.71")
    BigDecimal sharpe
  ) {
  }

  @Schema(description = "거래일 하나의 원화 · 달러 수익")
  public record ProfitPoint(
    @Schema(description = "거래일", example = "2024-09-18")
    LocalDate date,

    @Schema(description = "평가손익 + 실현 손익 + 받은 배당 − 수수료를 그 날짜 환율로 바꾼 원화", example = "1250000")
    BigDecimal profitKrw,

    @Schema(description = "그 날짜까지 들고 있던 종목 매수 금액이 가장 컸을 때를 그 날짜 환율로 바꾼 원화(투자 원금)", example = "6024750")
    BigDecimal investedKrw,

    @Schema(description = "평가손익 + 실현 손익 + 받은 배당 − 수수료(달러)", example = "925.40")
    BigDecimal profitUsd,

    @Schema(description = "그 날짜에 들고 있던 종목 매수 금액(달러)", example = "4460.00")
    BigDecimal investedUsd,

    @Schema(description = "그 날짜에 들고 있던 종목의 평가손익(달러)", example = "512.30")
    BigDecimal unrealizedUsd
  ) {
  }
}
