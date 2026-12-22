package com.muscat.backtest.domain.dto.request;

import com.muscat.backtest.common.constants.BacktestConstants.RequestLimit;
import com.muscat.backtest.common.enums.type.ComparisonType;
import com.muscat.commonlib.constants.CommonConstants;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.List;
import lombok.Data;
import lombok.EqualsAndHashCode;
import tools.jackson.databind.annotation.JsonDeserialize;

@Schema(description = "종목 간 비교 분석 요청")
@Data
@EqualsAndHashCode(callSuper = true)
public class SymbolComparisonRequest extends BaseComparisonRequest {

  @Schema(description = "비교할 종목 코드 목록(10개까지)", example = "[\"AAPL\", \"MSFT\", \"GOOGL\"]", requiredMode = Schema.RequiredMode.REQUIRED)
  @NotEmpty(message = "비교할 종목들은 최소 2개 이상이어야 합니다")
  @Size(max = RequestLimit.MAX_COMPARISON_ITEMS, message = "비교할 종목은 10개까지입니다")
  @JsonDeserialize(contentUsing = SymbolDeserializer.class)
  private List<@NotBlank(message = "종목 코드는 필수입니다") @Pattern(regexp = CommonConstants.SYMBOL_PATTERN, message = SymbolDeserializer.MESSAGE) String> symbols;

  @Override
  public ComparisonType getComparisonType() {
    return ComparisonType.SYMBOLS;
  }
}
