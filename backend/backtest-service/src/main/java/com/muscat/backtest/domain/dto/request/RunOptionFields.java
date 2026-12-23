package com.muscat.backtest.domain.dto.request;

import com.muscat.backtest.common.enums.type.PeriodEnd;
import com.muscat.backtest.domain.calculation.TradeCosts;
import java.math.BigDecimal;

// 백테스트 요청이 같이 받는 옵션 칸(비우면 null, 배당 세율만 비우면 0.15)
public interface RunOptionFields {

  BigDecimal getPurchaseFxRate();

  BigDecimal getCurrentFxRate();

  Boolean getReinvestDividends();

  BigDecimal getTradingFeeRate();

  BigDecimal getSlippageRate();

  BigDecimal getDividendTaxRate();

  Boolean getCapitalGainsTax();

  PeriodEnd getPeriodEnd();

  Boolean getYearEndHarvest();

  // 사고파는 비용(비운 칸은 0)
  default TradeCosts tradeCosts() {
    return TradeCosts.of(getTradingFeeRate(), getSlippageRate());
  }
}
