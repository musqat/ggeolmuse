package com.muscat.backtest.domain.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Schema(description = "이동평균 교차 기간 민감도 격자 요청(짧은 · 긴 기간 후보마다 같은 설정으로 실행, 이력에는 남기지 않음)")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class MaSensitivityRequest {

  @Schema(description = "기간을 뺀 나머지 설정(종목 · 기간 · 원금 · 매도 규칙 · 체결 시점, 짧은 · 긴 기간은 고른 칸)", requiredMode = Schema.RequiredMode.REQUIRED)
  @NotNull(message = "전략 설정은 필수입니다")
  @Valid
  private MaCrossStrategyRequest strategy;

  @Schema(description = "짧은 기간 후보(거래일 2 ~ 250, 6개까지)", example = "[10, 20, 30]")
  @NotEmpty(message = "짧은 기간 후보는 필수입니다")
  @Size(max = 6, message = "짧은 기간 후보는 6개까지입니다")
  private List<@NotNull @Min(value = 2, message = "이동평균 기간은 2 이상입니다") @Max(value = 250, message = "이동평균 기간은 250 이하입니다") Integer> shortWindows;

  @Schema(description = "긴 기간 후보(거래일 2 ~ 250, 6개까지)", example = "[50, 60, 120]")
  @NotEmpty(message = "긴 기간 후보는 필수입니다")
  @Size(max = 6, message = "긴 기간 후보는 6개까지입니다")
  private List<@NotNull @Min(value = 2, message = "이동평균 기간은 2 이상입니다") @Max(value = 250, message = "이동평균 기간은 250 이하입니다") Integer> longWindows;
}
