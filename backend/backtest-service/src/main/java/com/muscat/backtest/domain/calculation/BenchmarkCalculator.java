package com.muscat.backtest.domain.calculation;

import com.muscat.backtest.common.util.PriceLookup;
import com.muscat.backtest.domain.dto.market.DividendHistoryDto;
import com.muscat.backtest.domain.dto.response.Benchmark;
import com.muscat.backtest.domain.dto.response.PerformanceMetrics;
import com.muscat.backtest.domain.engine.DividendReinvestor;
import com.muscat.backtest.domain.engine.HoldingEvents;
import com.muscat.backtest.domain.model.RunOptions;
import com.muscat.backtest.domain.model.StrategyTransaction;
import com.muscat.commonlib.dto.OHLCPriceDto;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.TreeMap;
import org.jspecify.annotations.Nullable;

/**
 * 타이밍 전략과 같은 종목을 첫 거래일부터 들고만 있었을 때의 수익 · 낙폭 · 시장 노출
 */
public final class BenchmarkCalculator {

  private BenchmarkCalculator() {
  }

  // 요청 시작 ~ 평가일 시세 · 세후 배당으로 보유 지수 · 지표와 전략의 노출 비율(거래가 없거나 시세가 둘보다 적으면 없음)
  public static @Nullable Benchmark of(Map<LocalDate, OHLCPriceDto> priceMap, List<StrategyTransaction> transactions,
                                       RunOptions options, @Nullable DividendHistoryDto dividends,
                                       @Nullable PerformanceMetrics strategy) {
    TreeMap<LocalDate, BigDecimal> closes = new TreeMap<>();
    priceMap.forEach((date, price) -> {
      if (!date.isBefore(options.start()) && !date.isAfter(options.valuationDate()) && PriceLookup.isUsable(price)) {
        closes.put(date, PriceLookup.effectiveClose(price));
      }
    });
    if (transactions.isEmpty() || closes.size() < 2) {
      return null;
    }

    List<LocalDate> dates = new ArrayList<>(closes.keySet());
    List<Double> index = heldIndex(closes, DividendReinvestor.plan(dividends, priceMap.values(),
      HoldingEvents.dividendsUntil(options, priceMap)), options);
    PerformanceMetrics held = PerformanceCalculator.compute(dates, index, options.start());

    BigDecimal totalReturn = BigDecimal.valueOf((index.getLast() - 1) * 100).setScale(2, RoundingMode.HALF_UP);
    BigDecimal excess = strategy == null || strategy.cagr() == null || held.cagr() == null
      ? null
      : strategy.cagr().subtract(held.cagr());
    return new Benchmark(totalReturn, held.cagr(), held.mdd(), excess, exposurePercent(dates, transactions));
  }

  // 첫 거래일 종가에 산 주식의 날마다 가치 ÷ 첫날 가치(세후 배당은 배당락일부터 현금으로, 재투자를 켜면 더 사는 날 주식으로)
  private static List<Double> heldIndex(NavigableMap<LocalDate, BigDecimal> closes, List<DividendReinvestor.Plan> dividends,
                                        RunOptions options) {
    NavigableMap<LocalDate, Double> bought = new TreeMap<>(Map.of(closes.firstKey(), 1.0));
    NavigableMap<LocalDate, Double> received = new TreeMap<>();
    for (DividendReinvestor.Plan dividend : dividends) {
      double held = sum(bought.headMap(dividend.exDate()));
      double afterTax = BacktestCalculations.afterDividendTax(dividend.amount(), options.dividendTaxRate(), false)
        .doubleValue() * held;
      if (options.reinvestDividends()) {
        bought.merge(dividend.tradedOn(), afterTax / dividend.price().doubleValue(), Double::sum);
      } else {
        received.merge(dividend.exDate(), afterTax, Double::sum);
      }
    }
    double first = closes.firstEntry().getValue().doubleValue();
    return closes.entrySet().stream()
      .map(close -> (close.getValue().doubleValue() * sum(bought.headMap(close.getKey(), true))
        + sum(received.headMap(close.getKey(), true))) / first)
      .toList();
  }

  private static double sum(Map<LocalDate, Double> values) {
    return values.values().stream().mapToDouble(Double::doubleValue).sum();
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
