package com.muscat.marketdata.domain.dto;

import com.muscat.marketdata.domain.entity.FxRate;
import java.math.BigDecimal;
import java.time.LocalDate;

// 하루 환율(원/USD) 응답
public record FxRateDto(LocalDate date, BigDecimal rate, String currencyPair) {

  public static FxRateDto from(FxRate fxRate) {
    return new FxRateDto(fxRate.getDate(), fxRate.getRate(), fxRate.getCurrencyPair());
  }
}
