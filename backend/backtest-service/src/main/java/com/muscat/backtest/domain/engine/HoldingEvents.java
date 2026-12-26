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
import java.util.TreeSet;
import java.util.function.Consumer;
import org.jspecify.annotations.Nullable;

// 단순 매수 · 적립식 · 조건부 매수가 산 거래에 배당 재투자 · 연말 정리 · 기간 끝 매도를 더함
public final class HoldingEvents {

  /** 재투자한 세후 배당 합(USD)과 연말 정리 거래 · 기간 끝 매도(없으면 null) */
  record Result(BigDecimal reinvested, List<StrategyTransaction> harvests, @Nullable StrategyTransaction endSale) {}

  private final RunOptions options;
  private final Map<LocalDate, OHLCPriceDto> priceMap;
  private final TradeFx fx;
  private final List<DividendReinvestor.Plan> reinvestments;
  private final NavigableSet<LocalDate> harvestDates;
  private final PeriodEndSale.@Nullable Quote endQuote;

  // 산 날과 상관없는 재투자 날 · 연말 정리 날 · 기간 끝 매도 가격을 한 번만 정함
  HoldingEvents(RunOptions options, Map<LocalDate, OHLCPriceDto> priceMap, @Nullable DividendHistoryDto dividends,
                BigDecimal valuationPrice, FxRates dailyFx, BigDecimal valuationFx) {
    this.options = options;
    this.priceMap = priceMap;
    this.fx = new TradeFx(options.purchaseFxRate(), dailyFx, valuationFx);
    this.reinvestments = options.reinvestDividends()
      ? DividendReinvestor.plan(dividends, priceMap.values(), dividendsUntil(options, priceMap))
      : List.of();
    this.harvestDates = YearEndHarvest.dates(options, priceMap);
    this.endQuote = options.sellAtEnd()
      ? PeriodEndSale.Quote.of(priceMap, valuationPrice, options, dailyFx, valuationFx)
      : null;
  }

  // 배당을 받는 마지막 날(기간 끝에 팔면 판 날, 아니면 평가일)
  public static LocalDate dividendsUntil(RunOptions options, Map<LocalDate, OHLCPriceDto> priceMap) {
    return options.sellAtEnd() ? PeriodEndSale.saleDate(priceMap, options.valuationDate()) : options.valuationDate();
  }

  // 받은 거래 목록에 바로 더함(dividendAsCost 면 재투자한 배당을 달러 원가로 남김)
  Result apply(List<StrategyTransaction> transactions, boolean dividendAsCost) {
    List<StrategyTransaction> harvests = new ArrayList<>();
    NavigableSet<LocalDate> due = new TreeSet<>(harvestDates);
    Consumer<LocalDate> harvestBefore = before -> {
      while (!due.isEmpty() && due.first().isBefore(before)) {
        harvests.addAll(harvest(transactions, due.pollFirst()));
      }
    };
    BigDecimal reinvested = DividendReinvestor.reinvest(transactions, reinvestments, options.dividendTaxRate(), fx,
      dividendAsCost, harvestBefore);
    if (options.yearEndHarvest()) {
      harvestBefore.accept(options.valuationDate().plusDays(1));
      transactions.sort(Comparator.comparing(StrategyTransaction::tradedOn));
    }
    StrategyTransaction endSale = endQuote == null
      ? null
      : endQuote.sell(shares(transactions), StrategyCalculator.holdingCost(transactions), options.costs());
    if (endSale != null) {
      transactions.add(endSale);
    }
    return new Result(reinvested, harvests, endSale);
  }

  // 받은 날짜까지 거래로 연말 정리해 목록에 더한 판 거래 · 다시 산 거래(받은 날짜에 주식이 없거나 팔 것이 없으면 빈 목록)
  private List<StrategyTransaction> harvest(List<StrategyTransaction> transactions, LocalDate date) {
    List<StrategyTransaction> held = transactions.stream()
      .filter(tx -> !tx.tradedOn().isAfter(date))
      .sorted(Comparator.comparing(StrategyTransaction::tradedOn))
      .toList();
    BigDecimal shares = shares(held);
    if (!Decimals.isPositive(shares)) {
      return List.of();
    }
    TradeCosts costs = options.costs();
    YearEndHarvest.Trade trade = YearEndHarvest.single(date, held,
      PriceLookup.effectiveClose(Objects.requireNonNull(priceMap.get(date))), shares, StrategyCalculator.holdingCost(held),
      costs, fx.on(date), fx.defaultDate(date) != null);
    if (trade == null) {
      return List.of();
    }
    List<StrategyTransaction> pair = List.of(trade.sale(), trade.rebuy());
    transactions.addAll(pair);
    return pair;
  }

  private static BigDecimal shares(List<StrategyTransaction> transactions) {
    return transactions.stream().map(StrategyTransaction::getShares).reduce(BigDecimal.ZERO, BigDecimal::add);
  }
}
