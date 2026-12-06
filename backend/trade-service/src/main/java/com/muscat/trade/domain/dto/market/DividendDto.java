package com.muscat.trade.domain.dto.market;

import java.math.BigDecimal;

public record DividendDto(
  String exDate,
  BigDecimal amount
) {
}
