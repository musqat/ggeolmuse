package com.muscat.backtest.domain.engine;

import com.muscat.backtest.common.util.FxRates;
import java.math.BigDecimal;
import java.time.LocalDate;
import org.jspecify.annotations.Nullable;

// 사고판 날 환율: 수동 환율, 없으면 받은 날짜 환율, 그것도 없으면 평가일 환율
record TradeFx(@Nullable BigDecimal manualRate, FxRates dailyFx, BigDecimal valuationRate) {

  BigDecimal on(LocalDate date) {
    if (manualRate != null) {
      return manualRate;
    }
    BigDecimal rate = dailyFx.get(date);
    return rate != null ? rate : valuationRate;
  }

  // 기본 환율로 채운 날이면 받은 날짜(수동 환율이거나 아니면 null)
  @Nullable LocalDate defaultDate(LocalDate date) {
    return manualRate == null && dailyFx.isDefault(date) ? date : null;
  }
}
