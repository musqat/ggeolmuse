package com.muscat.trade.domain.dto.request;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.muscat.commonlib.constants.CommonConstants;
import com.muscat.commonlib.validation.StorableDate;
import com.muscat.trade.common.constants.TradeConstants;
import com.muscat.trade.common.enums.type.PriceType;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import java.math.BigDecimal;
import java.time.LocalDate;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Schema(description = "거래 가능 수량 조회 요청 정보")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class TradingCapacityRequestDto {

  @Schema(description = "계좌 ID", example = "12345678", requiredMode = Schema.RequiredMode.REQUIRED)
  @NotBlank(message = "계좌 ID는 필수입니다")
  @Pattern(regexp = TradeConstants.ACCOUNT_ID_PATTERN, message = "유효하지 않은 계좌 ID 형식입니다")
  private String accountId;

  @Schema(description = "종목 심볼", example = "AAPL", requiredMode = Schema.RequiredMode.REQUIRED)
  @NotBlank(message = "종목 심볼은 필수입니다")
  @Pattern(regexp = CommonConstants.SYMBOL_PATTERN, message = "종목 심볼 형식이 올바르지 않습니다")
  private String symbol;

  @Schema(description = "거래 날짜", example = "2024-09-18", requiredMode = Schema.RequiredMode.REQUIRED)
  @NotNull(message = "거래 날짜는 필수입니다")
  @StorableDate
  private LocalDate tradeDate;

  @Schema(description = "가격 유형. 비우면 CLOSE", example = "CLOSE", allowableValues = {"OPEN",
    "HIGH", "LOW", "CLOSE", "MANUAL"})
  private PriceType priceType;

  @Schema(description = "직접입력 가격 (priceType이 MANUAL일 때 필수)", example = "238.15")
  @DecimalMin(value = "0.000001", message = "직접입력 가격은 0.000001 이상이어야 합니다")
  @Digits(integer = 13, fraction = 6, message = "직접입력 가격은 정수 13자리 · 소수 6자리까지입니다")
  private BigDecimal manualPrice;

  // 직접입력인데 가격이 없으면 요청 단계에서 거절(가격 검증의 NPE 가 시세 오류로 바뀌는 것 방지)
  @JsonIgnore
  @Schema(hidden = true)
  @AssertTrue(message = "직접입력 가격은 필수입니다")
  public boolean isManualPriceValid() {
    return priceType != PriceType.MANUAL || manualPrice != null;
  }
}
