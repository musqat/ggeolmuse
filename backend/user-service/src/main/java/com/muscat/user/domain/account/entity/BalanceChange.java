package com.muscat.user.domain.account.entity;

import java.math.BigDecimal;

// 한 번에 바뀐 잔액(부호 있음)
public record BalanceChange(BigDecimal deltaKrw, BigDecimal deltaUsd) {

  static BalanceChange krw(BigDecimal amount) {
    return new BalanceChange(amount, BigDecimal.ZERO);
  }

  static BalanceChange usd(BigDecimal amount) {
    return new BalanceChange(BigDecimal.ZERO, amount);
  }
}
