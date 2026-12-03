package com.muscat.backtest.domain.dto.request;

import com.muscat.backtest.common.enums.type.ExecutionTiming;
import com.muscat.backtest.common.enums.type.TaxSale;
import java.math.BigDecimal;
import java.util.List;
import java.util.Locale;

// 신호에 따라 가진 돈 전부로 사고파는 전략(이동평균 교차 · 밴드) 요청의 공통 칸
public interface SignalStrategyRequest extends StrategyRequest {

  BigDecimal getInvestmentAmount();

  BigDecimal getPurchaseFxRate();

  BigDecimal getCurrentFxRate();

  Boolean getReinvestDividends();

  BigDecimal getTradingFeeRate();

  BigDecimal getDividendTaxRate();

  TaxSale getTaxSale();

  String getSignalSymbol();

  BigDecimal getTrailingStopRate();

  BigDecimal getTrailingSellRate();

  List<PartialTakeProfit> getPartialTakeProfits();

  ExecutionTiming getExecutionTiming();

  void setExecutionTiming(ExecutionTiming executionTiming);

  // 신호를 보는 대문자 종목(비우거나 매매 종목과 같으면 매매 종목)
  default String signalSymbolOrDefault() {
    String signal = getSignalSymbol() == null ? "" : getSignalSymbol().trim().toUpperCase(Locale.ROOT);
    return signal.isEmpty() || signal.equalsIgnoreCase(getSymbol()) ? getSymbol() : signal;
  }
}
