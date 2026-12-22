package com.muscat.backtest.domain.engine;

import com.muscat.backtest.common.enums.type.PeriodEnd;
import com.muscat.backtest.common.util.FxPath;
import com.muscat.backtest.common.util.FxRates;
import com.muscat.backtest.common.util.PriceLookup;
import com.muscat.backtest.domain.calculation.BacktestCalculations;
import com.muscat.backtest.domain.calculation.CapitalGainsTaxCalculator;
import com.muscat.backtest.domain.calculation.StrategyCalculationResult;
import com.muscat.backtest.domain.calculation.StrategyCalculator;
import com.muscat.backtest.domain.dto.market.DividendHistoryDto;
import com.muscat.backtest.domain.dto.market.FxRateDto;
import com.muscat.backtest.domain.dto.request.RequestOptions;
import com.muscat.backtest.domain.dto.request.StrategyRequest;
import com.muscat.backtest.domain.dto.response.CapitalGainsTax;
import com.muscat.backtest.domain.dto.response.StrategyResponse;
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
import java.util.NavigableSet;
import java.util.Objects;
import java.util.TreeSet;
import java.util.function.Consumer;
import java.util.function.Function;
import org.jspecify.annotations.Nullable;

// 전략 공통 마무리: 평가일 시세 · 환율 → 총투자 · 환율 합 → 배당 재투자 · 연말 정리 → 기간 끝 매도 → 계산
public final class StrategyFinalizer {

  /** 마무리 결과(거래내역 + 계산결과 + 평가일 시세 + 일별 가치 · 지표) */
  public record Result(List<StrategyTransaction> transactions,
                       StrategyCalculationResult calculation,
                       StockPriceDto currentPrice,
                       StrategyPerformance.Result performance) {

    // 응답에 일별 평가 가치 · 통화별 지표를 채움
    public StrategyResponse fill(StrategyResponse response) {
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

    // 기간 안 납부가 없는 전략의 양도세
    public CapitalGainsTax capitalGainsTax() {
      return capitalGainsTax(CapitalGainsTaxCalculator.Payments.NONE);
    }
  }

  // 마무리 계산에 쓰는 요청 값(종목 · 기간 · 오늘 · 수동 환율 · 배당 재투자 · 세율 · 수수료 · 기간 끝 · 연말 정리 · 첫 매수 전 들고 있는 투자금)
  public record Settings(
    String symbol,
    LocalDate requestStart,
    LocalDate valuationDate,
    LocalDate today,
    BigDecimal manualCurrentFxRate,
    BigDecimal manualPurchaseFxRate,
    boolean reinvestEnabled,
    BigDecimal dividendTaxRate,
    PeriodEnd periodEnd,
    BigDecimal tradingFeeRate,
    boolean yearEndHarvest,
    @Nullable BigDecimal waitingKrw) {

    // 요청 공통 옵션으로 만든 설정(배당 재투자 · 연말 정리는 전략마다 정함)
    public static <R extends RequestOptions & StrategyRequest> Settings of(
      R request, LocalDate valuationDate, LocalDate today, boolean reinvestEnabled, boolean yearEndHarvest) {
      return new Settings(request.getSymbol(), request.getStartDate(), valuationDate, today, request.getCurrentFxRate(),
        request.getPurchaseFxRate(), reinvestEnabled, request.getDividendTaxRate(), request.getPeriodEnd(),
        request.getTradingFeeRate(), yearEndHarvest, null);
    }

    // 첫 매수 전까지 투자금을 현금으로 들고 기다리는 전략의 설정
    public Settings waitingWith(BigDecimal investmentKrw) {
      return new Settings(symbol, requestStart, valuationDate, today, manualCurrentFxRate, manualPurchaseFxRate,
        reinvestEnabled, dividendTaxRate, periodEnd, tradingFeeRate, yearEndHarvest, investmentKrw);
    }
  }

  private StrategyFinalizer() {}

  public static Result run(
    MarketDataPort marketData,
    Settings settings,
    List<StrategyTransaction> transactions,
    Map<LocalDate, OHLCPriceDto> priceMap,
    FxRates dailyFx) {
    String symbol = settings.symbol();
    LocalDate requestStart = settings.requestStart();
    LocalDate valuationDate = settings.valuationDate();
    LocalDate today = settings.today();
    BigDecimal manualCurrentFxRate = settings.manualCurrentFxRate();
    BigDecimal manualPurchaseFxRate = settings.manualPurchaseFxRate();
    boolean reinvestEnabled = settings.reinvestEnabled();
    BigDecimal dividendTaxRate = settings.dividendTaxRate();
    PeriodEnd periodEnd = settings.periodEnd();
    BigDecimal tradingFeeRate = settings.tradingFeeRate();
    boolean yearEndHarvest = settings.yearEndHarvest();

    StockPriceDto currentPrice = BacktestDataLookups.getPriceAt(
      marketData, symbol, valuationDate, today);

    FxRateDto currentFxRate = manualCurrentFxRate != null
      ? new FxRateDto(valuationDate, manualCurrentFxRate)
      : BacktestDataLookups.getFxRateAt(marketData, valuationDate, today);
    if (transactions.isEmpty()) {
      return empty(transactions, currentPrice, currentFxRate);
    }

    LocalDate firstPurchaseDate = transactions.getFirst().getDate();
    // 기간 끝에 팔면 판 날까지의 배당
    LocalDate dividendsUntil = PeriodEnd.sells(periodEnd) ? PeriodEndSale.saleDate(priceMap, valuationDate) : valuationDate;
    DividendHistoryDto dividendHistory = BacktestDataLookups.getDividendHistory(
      marketData, symbol, firstPurchaseDate, dividendsUntil);

    BigDecimal totalInvested = transactions.stream()
      .map(StrategyTransaction::getAmount)
      .reduce(BigDecimal.ZERO, BigDecimal::add);

    // 투자금으로 사들인 달러 합(평균 환율 = 투자금 합 ÷ 이 값)
    BigDecimal totalUsdBought = BacktestCalculations.totalUsdBought(transactions);

    NavigableSet<LocalDate> harvestDates = yearEndHarvest
      ? YearEndHarvest.dates(priceMap, requestStart, valuationDate)
      : new TreeSet<>();
    Consumer<LocalDate> harvestBefore = reinvestDate -> {
      while (!harvestDates.isEmpty() && harvestDates.first().isBefore(reinvestDate)) {
        harvest(transactions, harvestDates.pollFirst(), priceMap, manualPurchaseFxRate, dailyFx, tradingFeeRate);
      }
    };
    BigDecimal dividendsReinvested = DividendReinvestor.reinvest(
      marketData, dividendHistory, transactions, symbol,
      firstPurchaseDate, reinvestEnabled, dividendTaxRate, manualPurchaseFxRate, currentFxRate.rate(), dividendsUntil, harvestBefore);
    if (yearEndHarvest) {
      harvestBefore.accept(valuationDate.plusDays(1));
      transactions.sort(Comparator.comparing(StrategyTransaction::tradedOn));
    }

    if (PeriodEnd.sells(periodEnd)) {
      sellAtEnd(transactions, priceMap, valuationDate, currentPrice, currentFxRate.rate(), tradingFeeRate);
    }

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
      dividendHistory, Decimals.isPositive(dividendsReinvested), dividendTaxRate, requestStart, valuationDate,
      calculation.getTotalAssetKrw(), currentFxRate.rate(), settings.waitingKrw());

    return new Result(transactions, calculation, currentPrice, performance);
  }

  // 받은 날짜까지 거래로 연말 정리한 판 거래 · 다시 산 거래를 더함(받은 날짜에 주식이 없거나 팔 것이 없으면 그대로)
  private static void harvest(List<StrategyTransaction> transactions, LocalDate date,
                              Map<LocalDate, OHLCPriceDto> priceMap, @Nullable BigDecimal manualFxRate, FxRates dailyFx, BigDecimal feeRate) {
    List<StrategyTransaction> held = transactions.stream()
      .filter(tx -> !tx.tradedOn().isAfter(date))
      .sorted(Comparator.comparing(StrategyTransaction::tradedOn))
      .toList();
    BigDecimal shares = held.stream().map(StrategyTransaction::getShares).reduce(BigDecimal.ZERO, BigDecimal::add);
    if (!Decimals.isPositive(shares)) {
      return;
    }
    YearEndHarvest.Trade trade = YearEndHarvest.single(date, held, PriceLookup.effectiveClose(Objects.requireNonNull(priceMap.get(date))),
      shares, StrategyCalculator.holdingCost(held), feeRate,
      manualFxRate != null ? manualFxRate : Objects.requireNonNull(dailyFx.get(date)), manualFxRate == null && dailyFx.isDefault(date));
    if (trade != null) {
      transactions.add(trade.sale());
      transactions.add(trade.rebuy());
    }
  }

  // 남은 주식 전량의 기간 끝 매도를 거래에 더함(환율은 평가일 환율, 실현 손익은 보유분 원가 대비, 남은 주식이 없으면 그대로)
  private static void sellAtEnd(List<StrategyTransaction> transactions, Map<LocalDate, OHLCPriceDto> priceMap,
                                LocalDate valuationDate, StockPriceDto currentPrice, BigDecimal fxRate, BigDecimal feeRate) {
    BigDecimal shares = transactions.stream()
      .map(StrategyTransaction::getShares)
      .reduce(BigDecimal.ZERO, BigDecimal::add);
    StrategyTransaction sale = PeriodEndSale.of(shares, StrategyCalculator.holdingCost(transactions), priceMap,
      valuationDate, currentPrice.currentPrice(), feeRate, fxRate);
    if (sale != null) {
      transactions.add(sale);
    }
  }

  // 매수 0회 결과(투자 · 평가 · 수익 0, 일별 가치 · 지표 없음)
  private static Result empty(List<StrategyTransaction> transactions, StockPriceDto currentPrice,
                              FxRateDto currentFxRate) {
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
    return new Result(transactions, calculation, currentPrice,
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
