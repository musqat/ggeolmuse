package com.muscat.backtest.domain.engine;

import com.muscat.backtest.domain.calculation.PerformanceCalculator;
import com.muscat.backtest.domain.calculation.RelativeMetricsCalculator;
import com.muscat.backtest.domain.calculation.TradeCosts;
import com.muscat.backtest.domain.dto.response.DailyValue;
import com.muscat.backtest.domain.dto.response.IndexComparison;
import com.muscat.backtest.domain.dto.response.ProfitBreakdown;
import com.muscat.backtest.domain.dto.response.RelativeMetrics;
import com.muscat.backtest.domain.dto.response.SellToday;
import com.muscat.backtest.domain.dto.response.YearEndComparison;
import com.muscat.backtest.domain.model.Deposit;
import com.muscat.backtest.domain.model.StrategyTransaction;
import com.muscat.commonlib.util.Amounts;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.NavigableMap;
import java.util.function.BiFunction;
import org.jspecify.annotations.Nullable;

/**
 * 모두 판 실행과 지수 실행으로 손에 쥐는 돈 · 세후 수익률 · 수익 분해 · 지수와의 관계를 내는 계산기
 */
public final class SellTodayCalculator {

  private SellTodayCalculator() {
  }

  public static SellToday of(SoldRun run, @Nullable SoldRun index, @Nullable YearEndComparison yearEnd,
                             TradeCosts costs) {
    return new SellToday(Amounts.roundKrw(run.investedKrw()), Amounts.roundKrw(run.amountKrw()), returnPercent(run),
      cagr(run), cagrUsd(run), breakdown(run, costs), run.tax(), index == null ? null : comparison(run, index), yearEnd);
  }

  // 공제를 채우지 않은 실행과 채운 실행의 세금 · 비용 · 손에 쥐는 돈
  public static YearEndComparison yearEnd(SoldRun without, SoldRun with, TradeCosts costs) {
    return YearEndComparison.of(outcome(without, costs), outcome(with, costs));
  }

  private static YearEndComparison.Outcome outcome(SoldRun run, TradeCosts costs) {
    ProfitBreakdown parts = breakdown(run, costs);
    return new YearEndComparison.Outcome(parts.taxKrw(), parts.costKrw(), Amounts.roundKrw(run.amountKrw()));
  }

  private static IndexComparison comparison(SoldRun run, SoldRun index) {
    return new IndexComparison(IndexRun.SYMBOL, Amounts.roundKrw(index.amountKrw()), returnPercent(index), cagr(index),
      index.performance().metricsKrw(), index.performance().metricsUsd(),
      relative(run, index, RelativeMetricsCalculator::growthKrw),
      relative(run, index, RelativeMetricsCalculator::growthUsd));
  }

  // 연평균 수익률을 내는 1년 이상일 때만
  private static @Nullable RelativeMetrics relative(SoldRun run, SoldRun index,
      BiFunction<List<DailyValue>, List<Deposit>, NavigableMap<LocalDate, Double>> growth) {
    if (cagr(index) == null) {
      return null;
    }
    return RelativeMetricsCalculator.of(growth.apply(run.performance().dailyValues(), run.deposits()),
      growth.apply(index.performance().dailyValues(), index.deposits()));
  }

  private static BigDecimal returnPercent(SoldRun run) {
    return Amounts.calculateReturnRate(run.investedKrw(), run.amountKrw());
  }

  // 원화 연평균 수익률의 마지막 날 가치에서 남은 양도세를 뺀 값
  private static @Nullable BigDecimal cagr(SoldRun run) {
    List<DailyValue> values = run.performance().dailyValues();
    if (run.performance().metricsKrw() == null || values.isEmpty()) {
      return null;
    }
    return PerformanceCalculator.cagrAfter(run.performance().metricsKrw().cagr(), values.getFirst().date(),
      values.getLast().date(), run.amountKrw(), run.totalAssetKrw());
  }

  private static @Nullable BigDecimal cagrUsd(SoldRun run) {
    return run.performance().metricsUsd() == null ? null : run.performance().metricsUsd().cagr();
  }

  // 달러 몫은 평가일 환율로 바꾸고, 나머지 차이는 환율 몫
  static ProfitBreakdown breakdown(SoldRun run, TradeCosts costs) {
    BigDecimal costUsd = BigDecimal.ZERO;
    BigDecimal priceUsd = BigDecimal.ZERO;
    for (StrategyTransaction tx : run.transactions()) {
      if (tx.isTaxPayment()) {
        continue;
      }
      BigDecimal market = marketPrice(tx, costs);
      priceUsd = priceUsd.subtract(tx.getShares().multiply(market));
      costUsd = costUsd.add(tx.getPrice().subtract(market).multiply(tx.getShares()));
      if (tx.getFee() != null) {
        costUsd = costUsd.add(tx.getFee());
      }
    }
    BigDecimal price = Amounts.roundKrw(priceUsd.multiply(run.fxRate()));
    BigDecimal dividend = Amounts.roundKrw(run.dividendUsd().multiply(run.fxRate()));
    BigDecimal cost = Amounts.roundKrw(costUsd.multiply(run.fxRate()));
    BigDecimal tax = run.tax() == null ? BigDecimal.ZERO : run.tax().totalTaxKrw();
    BigDecimal profit = Amounts.roundKrw(run.amountKrw()).subtract(Amounts.roundKrw(run.investedKrw()));
    return new ProfitBreakdown(price, dividend, profit.subtract(price).subtract(dividend).add(cost).add(tax), cost, tax);
  }

  // 체결가에서 슬리피지를 걷어 낸 시세(배당 재투자는 종가에 삼)
  private static BigDecimal marketPrice(StrategyTransaction tx, TradeCosts costs) {
    if (tx.isReinvestment()) {
      return tx.getPrice();
    }
    return tx.isSell() ? costs.soldMarketPrice(tx.getPrice()) : costs.boughtMarketPrice(tx.getPrice());
  }
}
