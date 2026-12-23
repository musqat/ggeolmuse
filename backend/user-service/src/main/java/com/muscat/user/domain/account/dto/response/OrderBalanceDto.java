package com.muscat.user.domain.account.dto.response;

import com.muscat.user.domain.account.entity.Account;
import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;

@Schema(description = "주문 계산에 쓰는 계좌 잔액 · 비율")
public record OrderBalanceDto(
  @Schema(description = "USD 잔액", example = "1234.56")
  BigDecimal balanceUsd,

  @Schema(description = "수수료율", example = "0.001000")
  BigDecimal commissionRate,

  @Schema(description = "슬리피지율", example = "0.000500")
  BigDecimal slippageRate
) {

  public static OrderBalanceDto from(Account account) {
    return new OrderBalanceDto(account.getBalanceUsd(), account.getCommissionRate(), account.getSlippageRate());
  }
}
