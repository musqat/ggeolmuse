package com.muscat.backtest.domain.dto.request;

import com.muscat.backtest.common.constants.BacktestConstants.RequestLimit;
import com.muscat.backtest.common.enums.type.ComparisonType;
import com.muscat.backtest.domain.model.StrategyParameter;
import com.muscat.commonlib.constants.CommonConstants;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.List;
import lombok.Data;
import lombok.EqualsAndHashCode;
import tools.jackson.databind.annotation.JsonDeserialize;

@Schema(description = "투자 전략 비교 분석 요청")
@Data
@EqualsAndHashCode(callSuper = true)
public class StrategyComparisonRequest extends BaseComparisonRequest {

  @Schema(description = "비교할 종목 코드", example = "AAPL", requiredMode = Schema.RequiredMode.REQUIRED)
  @NotBlank(message = "종목 코드는 필수입니다")
  @Pattern(regexp = CommonConstants.SYMBOL_PATTERN, message = SymbolDeserializer.MESSAGE)
  @JsonDeserialize(using = SymbolDeserializer.class)
  private String symbol;

  @Schema(description = "비교할 전략 매개변수 목록(10개까지)", requiredMode = Schema.RequiredMode.REQUIRED)
  @NotEmpty(message = "비교할 전략은 최소 1개 이상이어야 합니다")
  @Size(max = RequestLimit.MAX_COMPARISON_ITEMS, message = "비교할 전략은 10개까지입니다")
  @Valid
  private List<@NotNull(message = "비교할 전략이 비어 있습니다") StrategyParameter> strategies;

  @Override
  public ComparisonType getComparisonType() {
    return ComparisonType.STRATEGIES;
  }

}
