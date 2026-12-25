package com.muscat.backtest.domain.engine;

import com.muscat.backtest.common.util.FxRates;
import com.muscat.backtest.common.util.PriceLookup;
import com.muscat.backtest.domain.calculation.StrategyCalculator;
import com.muscat.backtest.domain.calculation.TradeCosts;
import com.muscat.backtest.domain.dto.market.DividendHistoryDto;
import com.muscat.backtest.domain.model.RunOptions;
import com.muscat.backtest.domain.model.StrategyTransaction;
import com.muscat.commonlib.dto.OHLCPriceDto;
import com.muscat.commonlib.util.Decimals;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.NavigableSet;
import java.util.Objects;
import java.util.function.Consumer;
import org.jspecify.annotations.Nullable;

// 단순 매수 · 적립식 · 조건부 매수가 산 거래에 배당 재투자 · 연말 정리 · 기간 끝 매도를 더함
public final class HoldingEvents {

  /** 재투자한 세후 배당 합(USD)과 연말 정리 거래 · 기간 끝 매도(없으면 null) */
  record Result(BigDecimal reinvested, List<StrategyTransaction> harvests, @Nullable StrategyTransaction endSale) {}

  private final List<StrategyTransaction> transactions;
  private final RunOptions options;
  private final Map<LocalDate, OHLCPriceDto> priceMap;
  private final FxRates dailyFx;
  private final BigDecimal valuationFx;
  private final TradeFx fx;
  private final List<StrategyTransaction> harvests = new ArrayList<>();

  private HoldingEvents(List<StrategyTransaction> transactions, RunOptions options, Map<LocalDate, OHLCPriceDto> priceMap,
                        FxRates dailyFx, BigDecimal valuationFx) {
    this.transactions = transactions;
    this.options = options;
    this.priceMap = priceMap;
    this.dailyFx = dailyFx;
    this.valuationFx = valuationFx;
    this.fx = new TradeFx(options.purchaseFxRate(), dailyFx, valuationFx);
  }

  // 받은 거래 목록에 바로 더함(dividendAsCost 면 재투자한 배당을 달러 원가로 남김)
  static Result apply(List<StrategyTransaction> transactions, RunOptions options, Map<LocalDate, OHLCPriceDto> priceMap,
                      DividendHistoryDto dividends, BigDecimal valuationPrice, FxRates dailyFx, BigDecimal valuationFx,
                      boolean dividendAsCost) {
    return new HoldingEvents(transactions, options, priceMap, dailyFx, valuationFx)
      .run(dividends, valuationPrice, dividendAsCost);
  }

  // 배당을 받는 마지막 날(기간 끝에 팔면 판 날, 아니면 평가일)
  public static LocalDate dividendsUntil(RunOptions options, Map<LocalDate, OHLCPriceDto> priceMap) {
    return options.sellAtEnd() ? PeriodEndSale.saleDate(priceMap, options.valuationDate()) : options.valuationDate();
  }

  private Result run(DividendHistoryDto dividends, BigDecimal valuationPrice, boolean dividendAsCost) {
    NavigableSet<LocalDate> harvestDates = YearEndHarvest.dates(options, priceMap);
    Consumer<LocalDate> harvestBefore = before -> {
      while (!harvestDates.isEmpty() && harvestDates.first().isBefore(before)) {
        harvest(harvestDates.pollFirst());
      }
    };
    BigDecimal reinvested = options.reinvestDividends()
      ? DividendReinvestor.reinvest(transactions,
      DividendReinvestor.plan(dividends, priceMap.values(), dividendsUntil(options, priceMap)),
      options.dividendTaxRate(), fx, dividendAsCost, harvestBefore)
      : BigDecimal.ZERO;
    if (options.yearEndHarvest()) {
      harvestBefore.accept(options.valuationDate().plusDays(1));
      transactions.sort(Comparator.comparing(StrategyTransaction::tradedOn));
    }
    StrategyTransaction endSale = options.sellAtEnd()
      ? PeriodEndSale.of(shares(transactions), StrategyCalculator.holdingCost(transactions), priceMap, valuationPrice,
      options, dailyFx, valuationFx)
      : null;
    if (endSale != null) {
      transactions.add(endSale);
    }
    return new Result(reinvested, harvests, endSale);
  }

  // 받은 날짜까지 거래로 연말 정리한 판 거래 · 다시 산 거래를 더함(받은 날짜에 주식이 없거나 팔 것이 없으면 그대로)
  private void harvest(LocalDate date) {
    List<StrategyTransaction> held = transactions.stream()
      .filter(tx -> !tx.tradedOn().isAfter(date))
      .sorted(Comparator.comparing(StrategyTransaction::tradedOn))
      .toList();
    BigDecimal shares = shares(held);
    if (!Decimals.isPositive(shares)) {
      return;
    }
    TradeCosts costs = options.costs();
    YearEndHarvest.Trade trade = YearEndHarvest.single(date, held,
      PriceLookup.effectiveClose(Objects.requireNonNull(priceMap.get(date))), shares, StrategyCalculator.holdingCost(held),
      costs, fx.on(date), fx.defaultDate(date) != null);
    if (trade != null) {
      List<StrategyTransaction> pair = List.of(trade.sale(), trade.rebuy());
      transactions.addAll(pair);
      harvests.addAll(pair);
    }
  }

  private static BigDecimal shares(List<StrategyTransaction> transactions) {
    return transactions.stream().map(StrategyTransaction::getShares).reduce(BigDecimal.ZERO, BigDecimal::add);
  }
}
