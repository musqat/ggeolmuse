package com.muscat.backtest.domain.mapper;

import com.muscat.backtest.common.enums.type.StrategyType;
import com.muscat.backtest.domain.calculation.BacktestCalculations;
import com.muscat.backtest.domain.calculation.ComparisonCalculationResult;
import com.muscat.backtest.domain.calculation.StrategyCalculationResult;
import com.muscat.backtest.domain.dto.request.BaseComparisonRequest;
import com.muscat.backtest.domain.dto.request.SimulationRequest;
import com.muscat.backtest.domain.dto.request.StrategyRequest;
import com.muscat.backtest.domain.dto.response.ComparisonResponse;
import com.muscat.backtest.domain.dto.response.DailyValue;
import com.muscat.backtest.domain.dto.response.SimulationResponse;
import com.muscat.backtest.domain.dto.response.StrategyResponse;
import com.muscat.backtest.domain.model.ComparisonItem;
import com.muscat.backtest.domain.model.OptimalTiming;
import com.muscat.backtest.domain.model.SimulationCalculationResult;
import com.muscat.backtest.domain.model.SkippedRound;
import com.muscat.backtest.domain.model.StrategyTransaction;
import com.muscat.commonlib.dto.StockPriceDto;
import com.muscat.commonlib.util.Amounts;
import com.muscat.commonlib.util.Decimals;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.springframework.stereotype.Component;

@Component
public class ResponseMapper {

  // 전략 응답(유형 · 종목 · 기간은 요청에서)
  public StrategyResponse toStrategyResponse(
    StrategyRequest request,
    List<StrategyTransaction> transactions,
    StrategyCalculationResult calculation,
    StockPriceDto currentPrice,
    List<SkippedRound> skippedRounds) {

    return buildStrategyResponse(request.getStrategyType(), request.getSymbol(), request.getStartDate(),
      request.getEndDate(), transactions, calculation, currentPrice, skippedRounds);
  }

  public ComparisonResponse toComparisonResponse(
    BaseComparisonRequest request,
    List<ComparisonItem> items,
    ComparisonCalculationResult calculation) {

    return ComparisonResponse.builder()
      .comparisonType(request.getComparisonType())
      .startDate(request.getStartDate())
      .endDate(request.getEndDate())
      .investmentAmount(request.getInvestmentAmount())
      .items(items)
      .bestPerformer(withoutDetail(calculation.getBestPerformer()))
      .worstPerformer(withoutDetail(calculation.getWorstPerformer()))
      .averageReturn(calculation.getAverageReturn())
      .medianReturn(calculation.getMedianReturn())
      .build();
  }

  public SimulationResponse toSimulationResponse(
    SimulationRequest request, SimulationCalculationResult calculation, OptimalTiming timing, LocalDate currentDate) {

    BigDecimal remainingCash = calculation.remainingCash();
    return SimulationResponse.builder()
      .symbol(request.getSymbol())
      .purchaseDate(request.getPurchaseDate())
      .currentDate(currentDate)
      .investmentAmount(request.getInvestmentAmount())
      .purchasePrice(calculation.purchasePriceUsd())
      .shares(calculation.shares().setScale(6, Amounts.ROUND_MODE))
      .currentPrice(calculation.currentPriceUsd())
      .currentValue(Amounts.roundUsd(calculation.currentValueUsd()))
      .stockReturn(Amounts.roundUsd(calculation.stockReturn()))
      .stockReturnPercent(Amounts.roundUsd(calculation.stockReturnPercent()))
      .purchaseFxRate(calculation.purchaseFxRate())
      .currentFxRate(calculation.currentFxRate())
      .fxReturn(Amounts.roundUsd(calculation.fxReturn()))
      .fxReturnPercent(Amounts.roundUsd(calculation.fxReturnPercent()))
      .totalDividends(Amounts.roundUsd(calculation.totalDividends()))
      .dividendYield(Amounts.roundUsd(calculation.dividendYield()))
      .tradingFee(Amounts.roundUsd(calculation.tradingFee()))
      .remainingCash(Amounts.roundUsd(remainingCash))
      .totalReturnPercent(Amounts.roundUsd(calculation.totalReturnPercent()))
      .currentValueKrw(Amounts.roundKrw(calculation.currentValueKrw()))
      .remainingCashKrw(Amounts.roundKrw(
        Decimals.isPositive(remainingCash)
          ? Amounts.convertUsdToKrw(remainingCash, calculation.currentFxRate())
          : BigDecimal.ZERO))
      .totalAssetKrw(Amounts.roundKrw(calculation.totalAssetKrw()))
      .totalReturnKrw(Amounts.roundKrw(calculation.totalReturnKrw()))
      .optimalBuyDate(timing.buyDate())
      .optimalBuyPrice(timing.buyPrice() != null ? Amounts.roundUsd(timing.buyPrice()) : null)
      .optimalSellDate(timing.sellDate())
      .optimalSellPrice(timing.sellPrice() != null ? Amounts.roundUsd(timing.sellPrice()) : null)
      .optimalReturnPercent(
        timing.returnPercent() != null ? Amounts.roundUsd(timing.returnPercent()) : null)
      .dividendsReinvested(
        calculation.dividendsReinvested() != null ? Amounts.roundUsd(calculation.dividendsReinvested()) : null)
      .dividendReinvestDates(calculation.dividendReinvestDates())
      .build();
  }

  private StrategyResponse buildStrategyResponse(
    StrategyType strategyType,
    String symbol,
    LocalDate startDate,
    LocalDate endDate,
    List<StrategyTransaction> transactions,
    StrategyCalculationResult calculation,
    StockPriceDto currentPrice,
    List<SkippedRound> skippedRounds) {

    return StrategyResponse.builder()
      .symbol(symbol)
      .startDate(startDate)
      .endDate(endDate)
      .strategyType(strategyType)
      .transactions(transactions)
      .totalTransactions((int) transactions.stream().filter(tx -> !tx.isTaxPayment() && !tx.isYearEndHarvest()).count())
      .totalInvested(Amounts.roundKrw(calculation.getTotalInvested()))
      .totalShares(calculation.getTotalShares().setScale(6, Amounts.ROUND_MODE))
      .averagePrice(calculation.getAveragePrice() != null ? calculation.getAveragePrice().setScale(6, Amounts.ROUND_MODE) : null)
      .currentPrice(currentPrice.currentPrice())
      .currentValue(Amounts.roundUsd(calculation.getCurrentValue()))
      .currentValueKrw(Amounts.roundKrw(calculation.getCurrentValueKrw()))
      .totalAssetKrw(Amounts.roundKrw(calculation.getTotalAssetKrw()))
      .cashBalance(Amounts.roundUsd(calculation.getCashBalance()))
      .realizedProfit(Amounts.roundUsd(calculation.getRealizedProfit()))
      .totalReturnPercent(Amounts.roundUsd(calculation.getTotalReturnPercent()))
      .totalReturnKrw(Amounts.roundKrw(calculation.getTotalReturnKrw()))
      .averageFxRate(calculation.getAverageFxRate())
      .currentFxRate(calculation.getCurrentFxRate())
      .fxReturn(Amounts.roundUsd(calculation.getFxReturn()))
      .fxReturnPercent(Amounts.roundUsd(calculation.getFxReturnPercent()))
      .totalDividends(Amounts.roundUsd(calculation.getTotalDividends()))
      .dividendYield(Amounts.roundUsd(BacktestCalculations.calculateDividendYield(
        calculation.getTotalDividends(), calculation.getTotalShares(),
        currentPrice.currentPrice())))
      .skippedRounds(skippedRounds)
      .defaultFxDates(defaultFxDates(transactions, calculation))
      .dividendUnavailableSymbols(calculation.isDividendsUnavailable() ? List.of(symbol) : List.of())
      .build();
  }

  // 거래 · 평가일 가운데 기본 환율로 계산한 날(겹치지 않게 날짜순)
  private static List<LocalDate> defaultFxDates(List<StrategyTransaction> transactions,
                                                StrategyCalculationResult calculation) {
    java.util.stream.Stream<LocalDate> traded = transactions.stream().map(StrategyTransaction::getDefaultFxDate);
    return java.util.stream.Stream.concat(traded, java.util.stream.Stream.of(calculation.getDefaultFxValuationDate()))
      .filter(java.util.Objects::nonNull)
      .distinct()
      .sorted()
      .toList();
  }

  // 원래 응답을 뺀 최고 · 최저 항목
  private static ComparisonItem withoutDetail(ComparisonItem item) {
    return item == null ? null : item.toBuilder().additionalData(null).build();
  }

  // ComparisonItem 생성 메서드들
  public ComparisonItem toComparisonItemFromSimulation(SimulationResponse simulation, String name) {
    return ComparisonItem.builder()
      .name(name)
      .code(simulation.getSymbol())
      .category("SYMBOL")
      .totalInvested(simulation.getInvestmentAmount())
      .totalShares(simulation.getShares())
      .averagePrice(simulation.getPurchasePrice())
      .currentValue(simulation.getCurrentValue())
      .currentValueKrw(simulation.getCurrentValueKrw())
      .totalReturnPercent(simulation.getTotalReturnPercent())
      .totalReturnKrw(simulation.getTotalReturnKrw())
      .fxReturn(simulation.getFxReturn())
      .fxReturnPercent(simulation.getFxReturnPercent())
      .dividends(simulation.getTotalDividends())
      .capitalGainsTax(simulation.getCapitalGainsTax())
      .optimalBuyDate(
        simulation.getOptimalBuyDate() != null ? simulation.getOptimalBuyDate().toString() : null)
      .optimalBuyPrice(simulation.getOptimalBuyPrice())
      .optimalSellDate(
        simulation.getOptimalSellDate() != null ? simulation.getOptimalSellDate().toString() : null)
      .optimalSellPrice(simulation.getOptimalSellPrice())
      .optimalReturnPercent(simulation.getOptimalReturnPercent())
      // 비교 항목의 원래 응답에서 매수일별 수익률 뺌
      .additionalData(simulation.toBuilder()
        .dailyValues(DailyValue.withoutDrawdowns(simulation.getDailyValues())).purchaseDayReturns(List.of()).build())
      .build();
  }

  public ComparisonItem toComparisonItemFromStrategy(StrategyResponse strategy, String name) {
    return ComparisonItem.builder()
      .name(name)
      .code(strategy.getSymbol())
      .category("STRATEGY")
      .totalInvested(strategy.getTotalInvested())
      .totalShares(strategy.getTotalShares())
      .averagePrice(strategy.getAveragePrice())
      .currentValue(strategy.getCurrentValue())
      .currentValueKrw(strategy.getCurrentValueKrw())
      .totalReturnPercent(strategy.getTotalReturnPercent())
      .totalReturnKrw(strategy.getTotalReturnKrw())
      .fxReturn(strategy.getFxReturn())
      .fxReturnPercent(strategy.getFxReturnPercent())
      .dividends(strategy.getTotalDividends())
      .capitalGainsTax(strategy.getCapitalGainsTax())
      // 비교 항목의 원래 응답에서 이동평균 차트 · 체결 시점 뺌
      .additionalData(strategy.toBuilder()
        .dailyValues(DailyValue.withoutDrawdowns(strategy.getDailyValues())).signalChart(null).executionTiming(null)
        .build())
      .build();
  }
}
