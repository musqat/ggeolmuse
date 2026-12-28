package com.muscat.trade.domain.dto.request;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.muscat.commonlib.constants.CommonConstants;
import com.muscat.commonlib.idempotency.IdempotencyKey;
import com.muscat.commonlib.validation.StorableDate;
import com.muscat.trade.common.constants.TradeConstants;
import com.muscat.trade.common.enums.type.PriceType;
import com.muscat.trade.common.enums.type.TradeType;
import com.muscat.trade.domain.dto.OrderCommand;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDate;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@NoArgsConstructor
@Schema(description = "거래 요청 정보")
public class TradeRequestDto {

  @Schema(description = "계좌 ID", example = "12345", requiredMode = Schema.RequiredMode.REQUIRED)
  @NotBlank(message = "계좌 ID는 필수입니다")
  @Pattern(regexp = TradeConstants.ACCOUNT_ID_PATTERN, message = "계좌 ID는 18자리 이하 숫자만 허용됩니다")
  private String accountId;

  @Schema(description = "종목 심볼", example = "AAPL", requiredMode = Schema.RequiredMode.REQUIRED)
  @NotBlank(message = "종목 심볼은 필수입니다")
  @Size(min = TradeConstants.MIN_SYMBOL_LENGTH, max = TradeConstants.MAX_SYMBOL_LENGTH, message = "종목 심볼은 1-16자 이내여야 합니다")
  @Pattern(regexp = CommonConstants.SYMBOL_PATTERN, message = "종목 심볼은 대문자, 숫자, 마침표, 하이픈, ^ 만 허용됩니다")
  private String symbol;

  @Schema(description = "거래 수량", example = "10.5", requiredMode = Schema.RequiredMode.REQUIRED)
  @NotNull(message = "수량은 필수입니다")
  @DecimalMin(value = "0.000001", message = "수량은 0보다 커야 합니다")
  @Digits(integer = 9, fraction = 6, message = "수량은 정수 9자리 · 소수 6자리까지입니다")
  private BigDecimal quantity;

  @Schema(description = "거래일", example = "2024-09-18", requiredMode = Schema.RequiredMode.REQUIRED)
  @NotNull(message = "거래일은 필수입니다")
  @StorableDate
  private LocalDate tradeDate;

  @Schema(description = "가격 유형", example = "CLOSE", allowableValues = {"OPEN", "HIGH", "LOW",
    "CLOSE", "MANUAL"})
  private PriceType priceType = PriceType.CLOSE;

  // null 을 보내면 칸을 뺀 것과 같이 종가
  public void setPriceType(PriceType priceType) {
    this.priceType = priceType == null ? PriceType.CLOSE : priceType;
  }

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

  // 검증을 통과한 요청의 주문 명령(계좌 ID 는 형식 검증을 거친 숫자)
  public OrderCommand toCommand(String userId, TradeType tradeType, IdempotencyKey key) {
    return new OrderCommand(userId, Long.valueOf(accountId), symbol, quantity, tradeDate, priceType, manualPrice,
      tradeType, key);
  }
}
