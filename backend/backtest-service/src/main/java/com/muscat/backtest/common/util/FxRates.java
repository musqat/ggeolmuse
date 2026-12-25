package com.muscat.backtest.common.util;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import org.jspecify.annotations.Nullable;

// 날짜별 환율과 그중 환율이 없어 기본 환율로 채운 날
public record FxRates(Map<LocalDate, BigDecimal> rates, Set<LocalDate> defaulted) {

  public static final FxRates EMPTY = new FxRates(Map.of(), Set.of());

  // 날짜 문자열 키로 받은 일괄 환율(받지 못했으면 빈 값)
  public static FxRates ofBulk(@Nullable Map<String, BigDecimal> bulk) {
    if (bulk == null) {
      return EMPTY;
    }
    Map<LocalDate, BigDecimal> rates = new HashMap<>();
    bulk.forEach((date, rate) -> rates.put(LocalDate.parse(date), rate));
    return new FxRates(rates, Set.of());
  }

  public @Nullable BigDecimal get(LocalDate date) {
    return rates.get(date);
  }

  public boolean isDefault(LocalDate date) {
    return defaulted.contains(date);
  }

  public int size() {
    return rates.size();
  }
}
