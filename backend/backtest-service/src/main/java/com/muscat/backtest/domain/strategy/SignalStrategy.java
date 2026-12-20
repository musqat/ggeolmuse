package com.muscat.backtest.domain.strategy;

import com.muscat.backtest.common.enums.response.BacktestResponse;
import com.muscat.backtest.common.enums.type.ExecutionTiming;
import com.muscat.backtest.common.enums.type.SkipReason;
import com.muscat.backtest.common.exception.BacktestException;
import com.muscat.backtest.common.logging.BacktestLogger;
import com.muscat.backtest.common.util.FxRates;
import com.muscat.backtest.common.util.PriceLookup;
import com.muscat.backtest.domain.calculation.BenchmarkCalculator;
import com.muscat.backtest.domain.calculation.TradeStatsCalculator;
import com.muscat.backtest.domain.dto.request.RequestOptions;
import com.muscat.backtest.domain.dto.request.SignalStrategyRequest;
import com.muscat.backtest.domain.dto.request.StrategyRequest;
import com.muscat.backtest.domain.dto.response.StrategyResponse;
import com.muscat.backtest.domain.engine.CapitalGainsTaxPayer;
import com.muscat.backtest.domain.engine.StrategyFinalizer;
import com.muscat.backtest.domain.engine.TradeLedger;
import com.muscat.backtest.domain.engine.YearEndHarvest;
import com.muscat.backtest.domain.mapper.ResponseMapper;
import com.muscat.backtest.domain.model.SkippedRound;
import com.muscat.backtest.domain.model.StrategyTransaction;
import com.muscat.backtest.domain.port.MarketDataPort;
import com.muscat.backtest.domain.service.support.BacktestDataLookups;
import com.muscat.backtest.domain.validation.BacktestRequestValidator;
import com.muscat.commonlib.dto.OHLCPriceDto;
import com.muscat.commonlib.exception.BusinessException;
import com.muscat.commonlib.util.Decimals;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import lombok.extern.slf4j.Slf4j;
import org.jspecify.annotations.Nullable;

// 신호 전략 공통 매매: 매매 종목 일봉마다 신호대로 가진 돈 전부로 사거나 전량 팜(처음 매수는 원금, 이후 매수는 판 돈, 트레일링 스탑 · 부분 익절은 정한 몫)
@Slf4j
abstract class SignalStrategy<R extends RequestOptions & SignalStrategyRequest> implements InvestmentStrategy {

  // 모의 계좌 · 보유 · 트레일링 스탑 · 부분 익절과 첫 매수를 했는지
  private static final class Book {
    private final TradeLedger ledger;
    private final TradeLedger.Holding holding = new TradeLedger.Holding();
    private final PartialExits partials;
    private boolean started;

    private Book(TradeLedger ledger, PartialExits partials) {
      this.ledger = ledger;
      this.partials = partials;
    }

    // 첫 매수 전이거나 판 돈이 남았는지(판 돈을 양도세로 다 냈으면 사지 않음)
    private boolean buyable() {
      return !started || ledger.cash().signum() > 0;
    }

    // 원금(첫 매수)이나 판 돈 전부로 사고 트레일링 스탑 기준가 · 부분 익절 첫 단계를 엶(계획일은 신호 난 날)
    private void buy(SignalStrategyRequest request, LocalDate planned, LocalDate date, BigDecimal price,
                     String trigger) {
      StrategyTransaction buy = started
        ? ledger.buyWithCash(holding, planned, date, price, ledger.cash(), trigger, null)
        : ledger.buyWithDeposit(holding, planned, date, price, request.getInvestmentAmount(), trigger, null);
      started = true;
      partials.open(buy.getPrice(), buy.getPrice());
    }

    // 받은 날짜 · 가격으로 정한 주식 · 원가를 판 거래(계획일은 신호 난 날)
    private StrategyTransaction sell(LocalDate planned, LocalDate date, BigDecimal price, BigDecimal shares,
                                     BigDecimal cost, String trigger) {
      return ledger.sell(holding, planned, date, price, shares, cost, trigger, null);
    }

    // 보유 전량 매도
    private void sellAll(LocalDate planned, LocalDate date, BigDecimal price, String trigger) {
      sell(planned, date, price, holding.shares(), holding.cost(), trigger);
    }

    // 종가가 트레일링 스탑 다음 부분 익절에 닿으면 팔 몫(아니면 null)
    private @Nullable SaleShare partExit(BigDecimal close) {
      return partials.check(close, holding.shares(), holding.cost());
    }

    // 팔 몫을 받은 날짜 · 가격에 팖(계획일은 닿은 날, 다 팔았으면 true)
    private boolean sellPart(LocalDate planned, LocalDate date, BigDecimal price, SaleShare exit) {
      StrategyTransaction sale = sell(planned, date, price, exit.shares(), exit.cost(), exit.trigger());
      partials.sold(sale.getPrice());
      return exit.all();
    }
  }

  // 다음 거래일 시가에 팔 트레일링 스탑 · 부분 익절 몫과 닿은 날
  private record PartOrder(LocalDate signalDate, SaleShare exit) {}

  private final MarketDataPort marketData;
  private final ResponseMapper responseMapper;
  private final Class<R> requestType;
  private final Clock clock;

  SignalStrategy(MarketDataPort marketData, ResponseMapper responseMapper, Class<R> requestType, Clock clock) {
    this.marketData = marketData;
    this.responseMapper = responseMapper;
    this.requestType = requestType;
    this.clock = clock;
  }

  @Override
  public InvestmentStrategy withMarket(MarketDataPort market) {
    return copy(market, responseMapper, clock);
  }

  // 같은 종류 전략을 주어진 포트 · 매퍼 · 시계로
  abstract InvestmentStrategy copy(MarketDataPort market, ResponseMapper responseMapper, Clock clock);

  // 로그 · 오류 문구의 전략 이름
  abstract String label();

  // 신호 칸 검사
  abstract void validateSignal(R request);

  // 신호에 쓰는 가장 긴 기간(거래일)
  abstract int window(R request);

  abstract TradeSignal signal(R request, SignalPrices prices);

  @Override
  public StrategyResponse execute(StrategyRequest request) {
    // null 은 검증이 막음
    if (request != null && !requestType.isInstance(request)) {
      throw new BacktestException(BacktestResponse.STRATEGY_TYPE_MISMATCH);
    }
    return run(requestType.cast(request));
  }

  private StrategyResponse run(R request) {
    validate(request);
    // 빈 체결 시점을 정한 값으로(실행 뒤 저장하는 이력에도 그 값)
    request.setExecutionTiming(ExecutionTiming.orDefault(request.getExecutionTiming()));

    BacktestLogger.setStrategyContext(request.getUserId(), getStrategyType().name(), request.getSymbol());

    try {
      String signalSymbol = request.signalSymbolOrDefault();
      log.info("{} 전략 실행 시작: {} - 신호 {} · 신호 기간 {}일, 원금 {}원",
        label(), request.getSymbol(), signalSymbol, window(request), request.getInvestmentAmount());

      LocalDate today = LocalDate.now(clock);
      LocalDate actualEndDate = request.getEndDate().isAfter(today) ? today : request.getEndDate();

      CapitalGainsTaxPayer taxPayer = new CapitalGainsTaxPayer(Boolean.TRUE.equals(request.getCapitalGainsTax()));
      boolean separate = !signalSymbol.equals(request.getSymbol());
      LocalDate signalFrom = request.getStartDate().minusDays(SignalHolding.lookbackDays(window(request)));
      Map<LocalDate, OHLCPriceDto> priceMap = BacktestDataLookups.buildPriceMap(
        marketData, request.getSymbol(), separate ? request.getStartDate() : signalFrom, actualEndDate);
      SignalPrices prices = separate
        ? signalPrices(signalSymbol, signalFrom, request.getStartDate(), actualEndDate)
        : SignalPrices.of(priceMap);
      TradeSignal signal = signal(request, prices);
      StrategyPurchases trades = trade(request, priceMap, prices, signal, actualEndDate, taxPayer);

      StrategyFinalizer.Result finalized = StrategyFinalizer.run(
        marketData, StrategyFinalizer.Settings.of(request, actualEndDate, today, false, false)
          .waitingWith(request.getInvestmentAmount()), trades.transactions(),
        trades.priceMap(), trades.dailyFx());

      log.info("{} 전략 실행 완료: {} - 거래 {}건, 수익률 {}%",
        label(), request.getSymbol(), finalized.transactions().size(), finalized.calculation().getTotalReturnPercent());

      StrategyResponse response = finalized.fill(responseMapper.toStrategyResponse(
        request, finalized.transactions(), finalized.calculation(), finalized.currentPrice(), trades.skippedRounds()));
      response.setCapitalGainsTax(Boolean.TRUE.equals(request.getCapitalGainsTax())
        ? finalized.capitalGainsTax(taxPayer.payments())
        : null);
      response.setSignalChart(signal.chart(signalSymbol, request.getStartDate()));
      response.setExecutionTiming(request.getExecutionTiming());
      response.setTradeStats(TradeStatsCalculator.of(finalized.transactions(), request.getStartDate(), actualEndDate));
      response.setBenchmark(BenchmarkCalculator.of(trades.priceMap(), finalized.transactions(), request.getStartDate(),
        actualEndDate, finalized.performance().metricsUsd()));
      return response;

    } finally {
      BacktestLogger.clearContext();
    }
  }

  // 종목 · 기간 · 원금 · 신호 · 트레일링 스탑 · 부분 익절 칸 검사, 배당 재투자는 막음
  private void validate(R request) {
    BacktestRequestValidator.requireNonNull(request);
    BacktestRequestValidator.requireSymbol(request.getSymbol());
    BacktestRequestValidator.requireDateRange(request.getStartDate(), request.getEndDate());
    if (!Decimals.isPositive(request.getInvestmentAmount())) {
      throw new BacktestException(BacktestResponse.INVALID_INVESTMENT_AMOUNT);
    }
    validateSignal(request);
    BacktestRequestValidator.requireTrailingStop(request.getTrailingStopRate(), request.getTrailingSellRate());
    BacktestRequestValidator.requirePartialTakeProfits(request.getPartialTakeProfits());
    // 재투자 주식은 신호 매매 뒤에 더해져 매도와 순서가 맞지 않음
    if (Boolean.TRUE.equals(request.getReinvestDividends())) {
      throw new BacktestException(BacktestResponse.SELL_WITH_REINVEST);
    }
  }

  // 신호 종목 일봉(기간 안 일봉이 없으면 DATA_NOT_FOUND)
  private SignalPrices signalPrices(String symbol, LocalDate from, LocalDate start, LocalDate end) {
    SignalPrices prices = SignalPrices.of(BacktestDataLookups.buildPriceMap(marketData, symbol, from, end));
    if (prices.candles().isEmpty() || prices.candles().getLast().date().isBefore(start)) {
      throw new BacktestException(BacktestResponse.SIGNAL_DATA_NOT_FOUND);
    }
    return prices;
  }

  // 시작일부터 매매 종목 일봉마다 일봉 날짜까지의 신호로 보유 여부를 정하고 양도세를 낸 뒤 사고팖(계산이 실패한 날은 이유를 남기고 다음 거래일에 다시 봄)
  // 트레일링 스탑 다음 부분 익절을 신호로 팔지 않는 날만 보고, 다 팔면 새 매수 신호까지 사지 않음, 연말 정리 날은 사고판 뒤 연말 정리
  // 다음 거래일 시가 체결은 트레일링 스탑 · 부분 익절도 체결일 첫 매매(매도는 양도세 납부 전, 매수는 납부 뒤 남은 돈으로), 마지막 거래일 신호는 체결 안 함
  private StrategyPurchases trade(R request, Map<LocalDate, OHLCPriceDto> priceMap, SignalPrices signalPrices,
                                  TradeSignal signal, LocalDate actualEndDate, CapitalGainsTaxPayer taxPayer) {
    LocalDate start = request.getStartDate();
    List<OHLCPriceDto> candles = SignalPrices.usable(priceMap);
    FxRates fxRates = loadFxRates(request, candles, actualEndDate);

    List<SkippedRound> skippedRounds = new ArrayList<>();
    TradeLedger ledger = new TradeLedger(request.getTradingFeeRate(), request.getPurchaseFxRate(), fxRates,
      Boolean.TRUE.equals(request.getCapitalGainsTax()));
    Book book = new Book(ledger, PartialExits.of(request.getTrailingStopRate(), request.getTrailingSellRate(),
      request.getPartialTakeProfits()));
    TradeLedger.Holding position = book.holding;
    SignalHolding target = new SignalHolding(signal, signalPrices, start);
    Set<LocalDate> harvestDates = YearEndHarvest.enabled(request.getCapitalGainsTax(), request.getYearEndHarvest())
      ? YearEndHarvest.dates(priceMap, start, actualEndDate)
      : Set.of();
    boolean nextOpen = ExecutionTiming.nextDayOpen(request.getExecutionTiming());
    SignalOrder order = null;
    PartOrder partOrder = null;

    for (OHLCPriceDto candle : candles) {
      LocalDate date = candle.date();
      if (date.isBefore(start)) {
        continue;
      }
      boolean wanted = target.wanted(date);
      SignalOrder due = order;
      PartOrder partDue = partOrder;
      order = null;
      partOrder = null;
      try {
        BigDecimal close = PriceLookup.effectiveClose(candle);
        if (due != null && !due.buy() && position.held()) {
          book.sellAll(due.signalDate(), date, PriceLookup.effectiveOpen(candle), signal.sellTrigger());
        }
        // 닿은 뒤 바뀐 원가는 지금 보유 기준으로
        if (partDue != null && position.held() && book.sellPart(partDue.signalDate(), date,
          PriceLookup.effectiveOpen(candle), partDue.exit().rebased(position.shares(), position.cost()))) {
          target.soldOut();
          wanted = false;
        }
        // 양도세 낼 현금이 모자라면 당일 종가에 모자란 만큼 팖, 다 팔면 새 매수 신호까지 사지 않음
        if (ledger.sellAndPayTax(taxPayer, request.getTaxSale(), position, date, close) != null && !position.held()) {
          target.soldOut();
          wanted = false;
        }
        if (due != null && due.buy() && !position.held() && book.buyable()) {
          book.buy(request, due.signalDate(), date, PriceLookup.effectiveOpen(candle), signal.buyTrigger());
        }
        SignalAction action = SignalAction.of(position.held(), wanted, book.buyable(), nextOpen);
        order = action.order(date);
        if (action == SignalAction.BUY_NOW) {
          book.buy(request, date, date, close, signal.buyTrigger());
        } else if (action == SignalAction.SELL_NOW) {
          book.sellAll(date, date, close, signal.sellTrigger());
        } else if (action == SignalAction.NONE && position.held()) {
          SaleShare exit = book.partExit(close);
          if (exit != null && nextOpen) {
            partOrder = new PartOrder(date, exit);
          } else if (exit != null && book.sellPart(date, date, close, exit)) {
            target.soldOut();
          }
        }
        // 당일 사고팔기 뒤 연말 정리
        if (harvestDates.contains(date)) {
          ledger.harvestSingle(position, date, close);
        }
      } catch (BusinessException e) {
        skippedRounds.add(new SkippedRound(candle.date(), SkipReason.CALCULATION_ERROR));
        log.warn("{} {} 매매 계산 실패, 사고팔지 않음: {}", label(), candle.date(), e.getMessage());
      }
    }

    log.info("{} 전략 완료: 거래 {}건, 계산 실패 {}회", label(), ledger.transactions().size(), skippedRounds.size());
    return new StrategyPurchases(new ArrayList<>(ledger.transactions()), skippedRounds, priceMap, fxRates);
  }

  // 기간 첫 일봉부터 평가일까지 날마다 환율(기간 안 일봉이 없으면 DATA_NOT_FOUND, 수동 환율이면 빈 값)
  private FxRates loadFxRates(R request, List<OHLCPriceDto> candles, LocalDate actualEndDate) {
    LocalDate start = request.getStartDate();
    LocalDate firstInPeriod = candles.stream()
      .map(OHLCPriceDto::date)
      .filter(date -> !date.isBefore(start))
      .findFirst()
      .orElseThrow(() -> new BacktestException(BacktestResponse.DATA_NOT_FOUND));
    if (request.getPurchaseFxRate() != null) {
      return FxRates.EMPTY;
    }
    FxRates fxRates = BacktestDataLookups.buildDailyFxRateMap(marketData, firstInPeriod, actualEndDate);
    log.info("환율 데이터 조회 완료: {}개", fxRates.size());
    return fxRates;
  }
}
