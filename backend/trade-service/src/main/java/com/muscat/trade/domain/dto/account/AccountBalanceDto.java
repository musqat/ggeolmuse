package com.muscat.trade.domain.dto.account;

import java.math.BigDecimal;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

// 주문 계산에 쓰는 USD 잔액 · 수수료율 · 슬리피지율
@Getter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class AccountBalanceDto {

  private BigDecimal balanceUsd;
  private BigDecimal commissionRate;
  private BigDecimal slippageRate;
}
