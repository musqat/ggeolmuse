package com.muscat.trade.infra.client.dto;

import java.math.BigDecimal;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class AccountBalanceDto {

  private String accountId;
  private String accountName;
  private String accountNumber;

  private BigDecimal balanceUsd;
  private BigDecimal balanceKrw;

  private BigDecimal myAvgExchangeRate;
  private BigDecimal currentExchangeRate;

  private BigDecimal commissionRate;
  private BigDecimal slippageRate;
}
