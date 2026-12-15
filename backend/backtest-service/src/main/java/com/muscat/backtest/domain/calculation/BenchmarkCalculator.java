package com.muscat.backtest.domain.calculation;

import com.muscat.backtest.common.util.PriceLookup;
import com.muscat.backtest.domain.dto.response.Benchmark;
import com.muscat.backtest.domain.dto.response.PerformanceMetrics;
import com.muscat.backtest.domain.model.StrategyTransaction;
import com.muscat.commonlib.dto.OHLCPriceDto;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.jspecify.annotations.Nullable;

/**
 * 타이밍 전략과 같은 종목을 첫 거래일부터 들고만 있었을 때의 수익 · 낙폭 · 시장 노출
 */
public final class BenchmarkCalculator {

  private BenchmarkCalculator() {
  }

  // 요청 시작 ~ 평가일 시세로 보유 지수 · 지표와 전략의 노출 비율(거래가 없거나 시세가 둘보다 적으면 없음)
  public static @Nullable Benchmark of(Map<LocalDate, OHLCPriceDto> priceMap, List<StrategyTransaction> transactions,
                                       LocalDate requestStart, LocalDate valuationDate,
                                       @Nullable PerformanceMetrics strategy) {
    TreeMap<LocalDate, BigDecimal> closes = new TreeMap<>();
    priceMap.forEach((date, price) -> {
      if (!date.isBefore(requestStart) && !date.isAfter(valuationDate) && PriceLookup.isUsable(price)) {
        closes.put(date, PriceLookup.effectiveClose(price));
      }
    });
    if (transactions.isEmpty() || closes.size() < 2) {
      return null;
    }

    List<LocalDate> dates = new ArrayList<>(closes.keySet());
    double first = closes.firstEntry().getValue().doubleValue();
    List<Double> index = closes.values().stream().map(close -> close.doubleValue() / first).toList();
    PerformanceMetrics held = PerformanceCalculator.compute(dates, index, requestStart);

    BigDecimal totalReturn = BigDecimal.valueOf((index.getLast() - 1) * 100).setScale(2, RoundingMode.HALF_UP);
    BigDecimal excess = strategy == null || strategy.cagr() == null || held.cagr() == null
      ? null
      : strategy.cagr().subtract(held.cagr());
    return new Benchmark(totalReturn, held.cagr(), held.mdd(), excess, exposurePercent(dates, transactions));
  }

  // 그날 거래를 반영한 보유 주식이 0 보다 큰 거래일 ÷ 거래일(%)
  static BigDecimal exposurePercent(List<LocalDate> tradingDays, List<StrategyTransaction> transactions) {
    List<StrategyTransaction> sorted = transactions.stream().sorted(Comparator.comparing(StrategyTransaction::tradedOn)).toList();

    int next = 0;
    BigDecimal held = BigDecimal.ZERO;
    int heldDays = 0;

    for (LocalDate date : tradingDays) {
      while (next < sorted.size() && !sorted.get(next).tradedOn().isAfter(date)) {
        held = held.add(sorted.get(next).getShares());
        next++;
      }
      if (held.signum() > 0){
        heldDays++;
      }

    }

    return BigDecimal.valueOf(heldDays).multiply(BigDecimal.valueOf(100))
      .divide(BigDecimal.valueOf(tradingDays.size()), 2, RoundingMode.HALF_UP);
  }
}
