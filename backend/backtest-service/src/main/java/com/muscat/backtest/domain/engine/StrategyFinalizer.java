package com.muscat.backtest.domain.engine;

import com.muscat.backtest.common.util.FxPath;
import com.muscat.backtest.common.util.FxRates;
import com.muscat.backtest.domain.calculation.BacktestCalculations;
import com.muscat.backtest.domain.calculation.CapitalGainsTaxCalculator;
import com.muscat.backtest.domain.calculation.StrategyCalculationResult;
import com.muscat.backtest.domain.calculation.StrategyCalculator;
import com.muscat.backtest.domain.dto.market.DividendHistoryDto;
import com.muscat.backtest.domain.dto.market.FxRateDto;
import com.muscat.backtest.domain.dto.response.CapitalGainsTax;
import com.muscat.backtest.domain.dto.response.EarlierPrice;
import com.muscat.backtest.domain.dto.response.StrategyResponse;
import com.muscat.backtest.domain.model.RunOptions;
import com.muscat.backtest.domain.model.StrategyTransaction;
import com.muscat.backtest.domain.port.MarketDataPort;
import com.muscat.backtest.domain.service.support.BacktestDataLookups;
import com.muscat.commonlib.dto.OHLCPriceDto;
import com.muscat.commonlib.dto.StockPriceDto;
import com.muscat.commonlib.util.Decimals;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import org.jspecify.annotations.Nullable;

// 전략 공통 마무리: 평가일 시세 · 환율 → 총투자 · 환율 합 → 배당 재투자 · 연말 정리 → 기간 끝 매도 → 계산
public final class StrategyFinalizer {

  /** 마무리 결과(거래내역 + 계산결과 + 평가일 시세 + 평가일 전 종가 + 기간 배당 + 일별 가치 · 지표) */
  public record Result(List<StrategyTransaction> transactions,
                       StrategyCalculationResult calculation,
                       StockPriceDto currentPrice,
                       List<EarlierPrice> earlierPrices,
                       @Nullable DividendHistoryDto dividendHistory,
                       StrategyPerformance.Result performance) {

    // 응답에 평가일 전 종가로 계산한 종목 · 일별 평가 가치 · 통화별 지표를 채움
    public StrategyResponse fill(StrategyResponse response) {
      response.setEarlierPrices(earlierPrices);
      response.setDailyValues(performance.dailyValues());
      response.setMetricsKrw(performance.metricsKrw());
      response.setMetricsUsd(performance.metricsUsd());
      return response;
    }

    // 판 거래의 연도별 양도세 · 기간 안 납부와 총 자산 · 주식 평가 · 투자금 기준 세후 평가
    public CapitalGainsTax capitalGainsTax(CapitalGainsTaxCalculator.Payments payments) {
      return CapitalGainsTaxCalculator.of(CapitalGainsTaxCalculator.realizedGains(transactions), payments,
        calculation.getTotalAssetKrw(), calculation.getCurrentValueKrw(), calculation.getTotalInvested());
    }
  }

  private StrategyFinalizer() {}

  // 받은 거래에 배당 재투자 · 연말 정리 · 기간 끝 매도를 더하고 평가일 시세 · 환율로 평가(waitingKrw 는 첫 매수 전까지 현금으로 들고 기다리는 투자금)
  public static Result run(MarketDataPort marketData, String symbol, RunOptions options, @Nullable BigDecimal waitingKrw,
                           List<StrategyTransaction> transactions, Map<LocalDate, OHLCPriceDto> priceMap, FxRates dailyFx) {
    LocalDate valuationDate = options.valuationDate();
    BigDecimal manualPurchaseFxRate = options.purchaseFxRate();
    BigDecimal manualCurrentFxRate = options.currentFxRate();
    BigDecimal dividendTaxRate = options.dividendTaxRate();

    StockPriceDto currentPrice = BacktestDataLookups.getPriceAt(marketData, symbol, priceMap, valuationDate,
      options.today());
    List<EarlierPrice> earlierPrices = EarlierPrice.of(symbol, currentPrice.date(), options);

    FxRateDto currentFxRate = manualCurrentFxRate != null
      ? new FxRateDto(valuationDate, manualCurrentFxRate)
      : BacktestDataLookups.getFxRateAt(marketData, valuationDate, options.today());
    if (transactions.isEmpty()) {
      return empty(transactions, currentPrice, earlierPrices, currentFxRate);
    }

    LocalDate firstPurchaseDate = transactions.getFirst().getDate();
    // 요청 시작일부터, 기간 끝에 팔면 판 날까지의 배당
    LocalDate dividendsUntil = HoldingEvents.dividendsUntil(options, priceMap);
    DividendHistoryDto dividendHistory = BacktestDataLookups.getDividendHistory(
      marketData, symbol, options.start(), dividendsUntil);

    BigDecimal totalInvested = transactions.stream()
      .map(StrategyTransaction::getAmount)
      .reduce(BigDecimal.ZERO, BigDecimal::add);

    // 투자금으로 사들인 달러 합(평균 환율 = 투자금 합 ÷ 이 값)
    BigDecimal totalUsdBought = BacktestCalculations.totalUsdBought(transactions);

    BigDecimal dividendsReinvested = new HoldingEvents(options, priceMap, dividendHistory, currentPrice.currentPrice(),
      dailyFx, currentFxRate.rate()).apply(transactions, false).reinvested();

    // 배당 재투자 · 기간 끝 매도 후 총 보유 주식수
    BigDecimal totalShares = transactions.stream()
      .map(StrategyTransaction::getShares)
      .reduce(BigDecimal.ZERO, BigDecimal::add);

    BigDecimal totalDividends = BacktestCalculations.calculateTotalDividends(
      dividendHistory, transactions, firstPurchaseDate, valuationDate);

    StrategyCalculationResult calculation = StrategyCalculator.calculate(
        transactions, totalInvested, totalShares, totalUsdBought, currentPrice, currentFxRate,
        totalDividends, dividendsReinvested, dividendTaxRate).toBuilder()
      .dividendsUnavailable(dividendHistory.isUnavailable())
      .build();

    Function<LocalDate, BigDecimal> fxOn = fxPath(transactions, valuationDate, manualPurchaseFxRate,
      manualCurrentFxRate, currentFxRate.rate(), dailyFx);
    StrategyPerformance.Result performance = StrategyPerformance.of(transactions, priceMap, fxOn,
      dividendHistory, Decimals.isPositive(dividendsReinvested), dividendTaxRate, options.start(), valuationDate,
      calculation.getTotalAssetKrw(), currentFxRate.rate(), waitingKrw);

    return new Result(transactions, calculation, currentPrice, earlierPrices, dividendHistory, performance);
  }

  // 매수 0회 결과(투자 · 평가 · 수익 0, 일별 가치 · 지표 없음)
  private static Result empty(List<StrategyTransaction> transactions, StockPriceDto currentPrice,
                              List<EarlierPrice> earlierPrices, FxRateDto currentFxRate) {
    StrategyCalculationResult calculation = StrategyCalculationResult.builder()
      .totalInvested(BigDecimal.ZERO)
      .totalShares(BigDecimal.ZERO)
      .currentValue(BigDecimal.ZERO)
      .currentValueKrw(BigDecimal.ZERO)
      .totalDividends(BigDecimal.ZERO)
      .dividendsReinvested(BigDecimal.ZERO)
      .totalAssetKrw(BigDecimal.ZERO)
      .cashBalance(BigDecimal.ZERO)
      .realizedProfit(BigDecimal.ZERO)
      .totalReturnPercent(BigDecimal.ZERO)
      .totalReturnKrw(BigDecimal.ZERO)
      .fxReturn(BigDecimal.ZERO)
      .fxReturnPercent(BigDecimal.ZERO)
      .currentFxRate(currentFxRate.rate())
      .defaultFxValuationDate(currentFxRate.defaulted() ? currentFxRate.date() : null)
      .build();
    return new Result(transactions, calculation, currentPrice, earlierPrices, null,
      new StrategyPerformance.Result(List.of(), null, null));
  }

  // 날마다 원화 환율: 수동 환율이거나 시장 기록이 없으면 첫 매수 · 평가일 환율을 날짜 비례로, 아니면 기본 환율 날을 뺀 시장 환율
  static Function<LocalDate, BigDecimal> fxPath(List<StrategyTransaction> transactions,
                                                LocalDate valuationDate, BigDecimal manualPurchaseFxRate, BigDecimal manualCurrentFxRate,
                                                BigDecimal currentFxRate, FxRates dailyFx) {
    Map<LocalDate, BigDecimal> records = new HashMap<>();
    dailyFx.rates().forEach((date, rate) -> {
      if (!dailyFx.isDefault(date)) {
        records.put(date, rate);
      }
    });
    if (manualPurchaseFxRate != null || manualCurrentFxRate != null || records.isEmpty()) {
      return transactions.stream()
        .filter(tx -> Decimals.isPositive(tx.getAmount()))
        .min(Comparator.comparing(StrategyTransaction::tradedOn))
        .map(first -> FxPath.interpolated(first.tradedOn(), first.getFxRate(), valuationDate, currentFxRate))
        .orElse(date -> currentFxRate);
    }
    return FxPath.market(records, currentFxRate);
  }
}
