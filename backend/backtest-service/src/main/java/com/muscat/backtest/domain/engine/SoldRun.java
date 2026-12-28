package com.muscat.backtest.domain.engine;

import com.muscat.backtest.domain.calculation.BacktestCalculations;
import com.muscat.backtest.domain.calculation.CapitalGainsTaxCalculator;
import com.muscat.backtest.domain.dto.response.CapitalGainsTax;
import com.muscat.backtest.domain.dto.response.PortfolioResponse;
import com.muscat.backtest.domain.dto.response.StrategyResponse;
import com.muscat.backtest.domain.model.Deposit;
import com.muscat.backtest.domain.model.RunOptions;
import com.muscat.backtest.domain.model.SimulationCalculationResult;
import com.muscat.backtest.domain.model.StrategyTransaction;
import com.muscat.commonlib.util.Decimals;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * 기간 끝에 모두 판 실행 하나: 넣은 돈 · 총 자산(양도세를 다 내기 전) · 양도세 · 세후 배당(USD) · 평가일 환율 · 거래 · 입금 · 일별 가치와 지표
 */
public record SoldRun(BigDecimal investedKrw, BigDecimal totalAssetKrw, @Nullable CapitalGainsTax tax,
                      BigDecimal dividendUsd, BigDecimal fxRate, List<StrategyTransaction> transactions,
                      List<Deposit> deposits, StrategyPerformance.Result performance) {

  // 산 것이 없으면 null
  public static @Nullable SoldRun of(StrategyResponse response, RunOptions options) {
    if (response.getTransactions() == null || !Decimals.isPositive(response.getTotalInvested())) {
      return null;
    }
    return new SoldRun(response.getTotalInvested(), response.getTotalAssetKrw(), response.getCapitalGainsTax(),
      dividendUsd(response.getTransactions(), response.getTotalDividends(), options), response.getCurrentFxRate(),
      response.getTransactions(), Deposit.of(response.getTransactions(), response.getDailyValues()),
      new StrategyPerformance.Result(response.getDailyValues(), response.getMetricsKrw(), response.getMetricsUsd()));
  }

  // 산 것이 없으면 null
  public static @Nullable SoldRun of(PortfolioResponse response, List<PortfolioEngine.Dividend> dividends) {
    if (!Decimals.isPositive(response.totalInvestedKrw())) {
      return null;
    }
    return new SoldRun(response.totalInvestedKrw(), response.totalAssetKrw(), response.capitalGainsTax(),
      dividends.stream().map(PortfolioEngine.Dividend::amountUsd).reduce(BigDecimal.ZERO, BigDecimal::add),
      response.currentFxRate(), response.transactions(), Deposit.of(response.transactions(), response.dailyValues()),
      new StrategyPerformance.Result(response.dailyValues(), response.metricsKrw(), response.metricsUsd()));
  }

  // 받은 날짜에 한 번 산 결과
  public static SoldRun of(SimulationCalculationResult result, @Nullable CapitalGainsTax tax,
                           StrategyPerformance.Result performance, LocalDate boughtOn, RunOptions options) {
    return new SoldRun(result.investmentKrw(), result.totalAssetKrw(), tax,
      dividendUsd(result.taxTransactions(), result.totalDividends(), options), result.currentFxRate(),
      result.taxTransactions(), List.of(new Deposit(boughtOn, result.investmentKrw(), result.purchaseFxRate())),
      performance);
  }

  static SoldRun of(StrategyFinalizer.Result result, List<Deposit> deposits, RunOptions options) {
    return new SoldRun(result.calculation().getTotalInvested(), result.calculation().getTotalAssetKrw(),
      options.capitalGainsTax()
        ? result.capitalGainsTax(CapitalGainsTaxCalculator.Payments.NONE)
        : null,
      dividendUsd(result.transactions(), result.calculation().getTotalDividends(), options),
      result.calculation().getCurrentFxRate(), result.transactions(), deposits, result.performance());
  }

  // 양도세까지 뺀 손에 쥐는 돈(KRW)
  public BigDecimal amountKrw() {
    return tax == null ? totalAssetKrw : tax.afterTaxValueKrw();
  }

  // 더 산 배당이 있으면 더 산 금액 합, 아니면 세전 배당에서 배당세를 뺀 값
  private static BigDecimal dividendUsd(List<StrategyTransaction> transactions, @Nullable BigDecimal gross,
                                        RunOptions options) {
    BigDecimal reinvested = transactions.stream()
      .filter(StrategyTransaction::isReinvestment)
      .map(tx -> tx.getShares().multiply(tx.getPrice()))
      .reduce(BigDecimal.ZERO, BigDecimal::add);
    if (reinvested.signum() > 0) {
      return reinvested;
    }
    return gross == null ? BigDecimal.ZERO
      : BacktestCalculations.afterDividendTax(gross, options.dividendTaxRate(), false);
  }
}
