package com.muscat.backtest.domain.engine;

import com.muscat.backtest.common.util.FxRates;
import com.muscat.backtest.common.util.PriceLookup;
import com.muscat.backtest.domain.model.Deposit;
import com.muscat.backtest.domain.model.RunOptions;
import com.muscat.backtest.domain.port.MarketDataPort;
import com.muscat.backtest.domain.service.support.BacktestDataLookups;
import com.muscat.commonlib.dto.OHLCPriceDto;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.TreeMap;
import org.jspecify.annotations.Nullable;

/**
 * 지수 실행: 같은 날 넣은 같은 돈으로 S&P 500 ETF 를 사고 배당 · 연말 정리 · 비용 · 세금도 같게 해 기간 끝에 모두 팖
 */
public final class IndexRun {

  // S&P 500 지수를 따르는 ETF
  public static final String SYMBOL = "SPY";

  // 첫 입금일 뒤 지수 첫 일봉까지 기다리는 일수
  private static final int FIRST_TRADE_DAYS = 7;

  private IndexRun() {
  }

  // 입금마다 그날(휴장이면 다음 거래일, 없으면 마지막 거래일) 종가에 산 실행(입금이 없거나 지수 일봉이 첫 입금일에 닿지 않으면 null)
  public static @Nullable SoldRun of(MarketDataPort market, RunOptions options, List<Deposit> deposits) {
    if (deposits.isEmpty()) {
      return null;
    }
    LocalDate first = deposits.getFirst().date();
    Map<LocalDate, OHLCPriceDto> priceMap = BacktestDataLookups.buildPriceMap(market, SYMBOL, first,
      options.valuationDate());
    NavigableMap<LocalDate, OHLCPriceDto> candles = new TreeMap<>();
    priceMap.values().stream().filter(PriceLookup::isUsable).forEach(candle -> candles.put(candle.date(), candle));
    if (candles.isEmpty() || candles.firstKey().isAfter(first.plusDays(FIRST_TRADE_DAYS))) {
      return null;
    }
    FxRates fxRates = options.purchaseFxRate() != null
      ? FxRates.EMPTY
      : BacktestDataLookups.buildDailyFxRateMap(market, first, options.valuationDate());
    TradeLedger ledger = new TradeLedger(options, fxRates);
    TradeLedger.Holding holding = new TradeLedger.Holding();
    for (Deposit deposit : deposits) {
      Map.Entry<LocalDate, OHLCPriceDto> next = candles.ceilingEntry(deposit.date());
      OHLCPriceDto candle = (next != null ? next : candles.lastEntry()).getValue();
      ledger.buyWithDeposit(holding, deposit.date(), candle.date(), PriceLookup.effectiveClose(candle), deposit.krw(),
        SYMBOL, null);
    }
    RunOptions sold = options.soldAtEnd();
    return SoldRun.of(StrategyFinalizer.run(market, SYMBOL, sold, null, new ArrayList<>(ledger.transactions()), priceMap,
      fxRates), Deposit.of(ledger.transactions(), List.of()), sold);
  }
}
