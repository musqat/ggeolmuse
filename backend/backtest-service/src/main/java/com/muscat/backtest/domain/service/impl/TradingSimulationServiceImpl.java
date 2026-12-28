package com.muscat.backtest.domain.service.impl;

import com.muscat.backtest.common.enums.response.BacktestResponse;
import com.muscat.backtest.common.enums.type.BacktestType;
import com.muscat.backtest.common.exception.BacktestException;
import com.muscat.backtest.common.logging.BacktestLogger;
import com.muscat.backtest.common.util.FxPath;
import com.muscat.backtest.common.util.FxRates;
import com.muscat.backtest.common.util.PriceLookup;
import com.muscat.backtest.common.util.Settlement;
import com.muscat.backtest.domain.calculation.CapitalGainsTaxCalculator;
import com.muscat.backtest.domain.dto.market.DividendDto;
import com.muscat.backtest.domain.dto.market.DividendHistoryDto;
import com.muscat.backtest.domain.dto.market.FxRateDto;
import com.muscat.backtest.domain.dto.request.SimulationRequest;
import com.muscat.backtest.domain.dto.response.CapitalGainsTax;
import com.muscat.backtest.domain.dto.response.EarlierPrice;
import com.muscat.backtest.domain.dto.response.PurchaseDayReturn;
import com.muscat.backtest.domain.dto.response.SellToday;
import com.muscat.backtest.domain.dto.response.SimulationResponse;
import com.muscat.backtest.domain.engine.HoldingEvents;
import com.muscat.backtest.domain.engine.PurchaseDayReturns;
import com.muscat.backtest.domain.engine.SimulationCalculator;
import com.muscat.backtest.domain.engine.SimulationPerformance;
import com.muscat.backtest.domain.engine.SoldRun;
import com.muscat.backtest.domain.engine.StrategyPerformance;
import com.muscat.backtest.domain.engine.YearEndHarvest;
import com.muscat.backtest.domain.mapper.ResponseMapper;
import com.muscat.backtest.domain.model.OptimalTiming;
import com.muscat.backtest.domain.model.RunOptions;
import com.muscat.backtest.domain.model.SimulationCalculationResult;
import com.muscat.backtest.domain.model.SimulationContext;
import com.muscat.backtest.domain.port.MarketDataPort;
import com.muscat.backtest.domain.service.TradingSimulationService;
import com.muscat.backtest.domain.service.support.BacktestDataLookups;
import com.muscat.backtest.domain.service.support.BacktestHistoryRecorder;
import com.muscat.backtest.domain.service.support.HistoryResult;
import com.muscat.backtest.domain.service.support.RunMarketData;
import com.muscat.backtest.domain.service.support.SellTodayReporter;
import com.muscat.backtest.domain.validation.BacktestRequestValidator;
import com.muscat.commonlib.dto.OHLCPriceDto;
import com.muscat.commonlib.dto.StockPriceDto;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;


@Service
@RequiredArgsConstructor
@Slf4j
public class TradingSimulationServiceImpl implements TradingSimulationService {

  private final MarketDataPort marketDataPort;
  private final ResponseMapper responseMapper;
  private final BacktestHistoryRecorder backtestHistoryRecorder;
  private final Clock clock;

  @Override
  public TradingSimulationServiceImpl withMarket(MarketDataPort market) {
    return new TradingSimulationServiceImpl(market, responseMapper, backtestHistoryRecorder, clock);
  }

  @Override
  public SimulationResponse runSimulation(SimulationRequest request) {
    return runSimulation(request, true);
  }

  @Override
  public SimulationResponse runSimulation(SimulationRequest request, boolean recordHistory) {
    BacktestLogger.setBacktestContext(request.getUserId(), "SIMULATION", request.getSymbol());
    long startTime = System.currentTimeMillis();
    log.info("백테스팅 시뮬레이션 시작: {}", request);

    try {
      TradingSimulationServiceImpl run = withMarket(new RunMarketData(marketDataPort));
      SimulationResponse response = run.simulate(request, recordHistory);
      run.compareYearEnd(request, response);

      if (recordHistory) {
        response.setSellToday(run.sellToday(request));
        recordSimulationHistory(request, response);
      }

      log.info("백테스팅 시뮬레이션 완료: 수익률={}%, 실행시간={}ms", response.getTotalReturnPercent(),
        System.currentTimeMillis() - startTime);
      return response;
    } finally {
      BacktestLogger.clearContext();
    }
  }

  // ====== 헬퍼 메소드 ======

  // 시세 · 환율을 받아 계산한 시뮬레이션 결과(매수일별 수익률은 withPurchaseDays 일 때만)
  private SimulationResponse simulate(SimulationRequest request, boolean withPurchaseDays) {
    SimulationContext context = prepareSimulationContext(request);
    // 매수일 ~ 평가일 일봉과 일봉 날짜마다 환율
    List<OHLCPriceDto> candles = heldCandles(context);
    Map<String, BigDecimal> fxRates = bulkFxRates(candles, context.options());
    Function<LocalDate, BigDecimal> fx = fxPath(context, fxRates);
    SimulationCalculationResult calculation = SimulationCalculator.calculate(context, FxRates.ofBulk(fxRates));
    SimulationResponse response = buildSimulationResponse(context, calculation, candles, fxRates, fx);
    if (withPurchaseDays) {
      response.setPurchaseDayReturns(purchaseDayReturns(candles, context, calculation, fxRates));
    }
    return response;
  }

  // 기간 끝에 모두 파는 사본으로 낸 손에 쥐는 돈
  private @Nullable SellToday sellToday(SimulationRequest request) {
    RunOptions options = RunOptions.of(request, LocalDate.now(clock));
    SimulationContext context = prepareSimulationContext(request.yearEndVariant(options.yearEndHarvest()));
    List<OHLCPriceDto> candles = heldCandles(context);
    Map<String, BigDecimal> fxRates = bulkFxRates(candles, context.options());
    SimulationCalculationResult calculation = SimulationCalculator.calculate(context, FxRates.ofBulk(fxRates));
    return SellTodayReporter.of(marketDataPort, options, SoldRun.of(calculation,
      options.capitalGainsTax() ? capitalGainsTax(calculation) : null,
      SimulationPerformance.of(candles, fxPath(context, fxRates), calculation, context.valuationDate(),
        context.request().getPurchaseDate()),
      context.purchaseData().date(), context.options()));
  }

  // 연말 정리를 켠 2년 이상 결과에 기간 끝에 한 번에 판 양도세와 연말 정리하고 기간 끝에 판 양도세 비교를 더함
  private void compareYearEnd(SimulationRequest request, SimulationResponse response) {
    RunOptions options = RunOptions.of(request, LocalDate.now(clock));
    if (!options.comparesHarvest()) {
      return;
    }
    response.setCapitalGainsTax(response.getCapitalGainsTax().withHarvestComparison(YearEndHarvest.comparison(
      options.sellAtEnd(), response.getCapitalGainsTax().totalTaxKrw(),
      harvest -> totalTax(request.yearEndVariant(harvest)))));
  }

  // 일별 가치 · 지표 없이 낸 양도세 합
  private BigDecimal totalTax(SimulationRequest request) {
    SimulationContext context = prepareSimulationContext(request);
    Map<String, BigDecimal> fxRates = bulkFxRates(heldCandles(context), context.options());
    return capitalGainsTax(SimulationCalculator.calculate(context, FxRates.ofBulk(fxRates))).totalTaxKrw();
  }

  // 시뮬레이션 입력 컨텍스트 구성 (매수가·환율·평가일 시세·배당이력 조회)
  private SimulationContext prepareSimulationContext(SimulationRequest request) {
    BacktestRequestValidator.requireTradable(request.getSymbol());
    if (request.getSaleDate() != null) {
      BacktestRequestValidator.requireDateRange(request.getPurchaseDate(), request.getSaleDate());
    }
    LocalDate today = LocalDate.now(clock);
    BacktestRequestValidator.requirePurchased(request.getPurchaseDate(), today);
    RunOptions options = RunOptions.of(request, today);
    LocalDate valuationDate = options.valuationDate();

    Map<LocalDate, OHLCPriceDto> priceMap = loadPriceMap(request.getSymbol(),
      request.getPurchaseDate(), options);

    OHLCPriceDto purchaseData = getPurchasePrice(request.getSymbol(),
      request.getPurchaseDate(), valuationDate, priceMap);
    LocalDate tradeDate = purchaseData.date();

    // 수동 환율이 설정되어 있으면 사용, 없으면 실제로 산 날 환율(그날 환율이 없으면 기본 환율)
    FxRateDto purchaseFxRate;
    if (options.purchaseFxRate() != null) {
      purchaseFxRate = new FxRateDto(tradeDate, options.purchaseFxRate());
    } else {
      purchaseFxRate = BacktestDataLookups.getHistoricalFxRate(marketDataPort, tradeDate);
    }

    StockPriceDto valuationPrice = BacktestDataLookups.getPriceAt(marketDataPort, request.getSymbol(), priceMap,
      valuationDate, today);

    FxRateDto currentFxRate = options.currentFxRate() != null
      ? new FxRateDto(valuationDate, options.currentFxRate())
      : BacktestDataLookups.getFxRateAt(marketDataPort, valuationDate, today);

    // 배당 이력 조회 (실제 매수일 ~ 평가일, 기간 끝에 팔면 판 날까지)
    LocalDate dividendsUntil = HoldingEvents.dividendsUntil(options, priceMap);
    List<DividendDto> dividendList = marketDataPort.getDividendHistory(
      request.getSymbol(), tradeDate.toString(), dividendsUntil.toString());
    DividendHistoryDto dividendHistory = DividendHistoryDto.of(request.getSymbol(), dividendList);

    return new SimulationContext(request, options, purchaseData, purchaseFxRate,
      valuationPrice.currentPrice(), valuationPrice.date(), currentFxRate, dividendHistory, priceMap);
  }

  // 최적 타이밍 · 일별 가치 · 지표를 더한 응답
  private SimulationResponse buildSimulationResponse(SimulationContext context,
                                                     SimulationCalculationResult calculation, List<OHLCPriceDto> candles, Map<String, BigDecimal> fxRates,
                                                     Function<LocalDate, BigDecimal> fx) {
    OptimalTiming optimalTiming = calculateOptimalTiming(candles, fxRates);

    SimulationResponse response = responseMapper.toSimulationResponse(context.request(), calculation, optimalTiming,
      context.valuationDate());
    // 응답의 매수일은 실제로 산 날, 투자 금액은 주식 수로 샀으면 산 날 비용
    response.setPurchaseDate(context.purchaseData().date());
    response.setInvestmentAmount(calculation.investmentKrw());
    response.setDefaultFxDates(defaultFxDates(context));
    response.setDividendUnavailableSymbols(context.dividendHistory().isUnavailable()
      ? List.of(context.request().getSymbol())
      : List.of());
    response.setEarlierPrices(EarlierPrice.of(context.request().getSymbol(), context.priceDate(), context.options()));

    response.setCapitalGainsTax(context.options().capitalGainsTax() ? capitalGainsTax(calculation) : null);
    response.setTransactions(calculation.transactions());
    StrategyPerformance.Result performance = SimulationPerformance.of(candles, fx, calculation, context.valuationDate(),
      context.request().getPurchaseDate());
    response.setMetricsKrw(performance.metricsKrw());
    response.setMetricsUsd(performance.metricsUsd());
    response.setDailyValues(performance.dailyValues());
    return response;
  }

  // 판 거래의 양도세와 세후 평가
  private static CapitalGainsTax capitalGainsTax(SimulationCalculationResult calculation) {
    return CapitalGainsTaxCalculator.of(CapitalGainsTaxCalculator.realizedGains(calculation.taxTransactions()),
      CapitalGainsTaxCalculator.Payments.NONE, calculation.totalAssetKrw(), calculation.currentValueKrw(),
      calculation.investmentKrw());
  }

  // 매수일별 수익률(기간 환율을 못 받았거나 계산이 실패하면 빈 목록, 결과는 그대로)
  private List<PurchaseDayReturn> purchaseDayReturns(List<OHLCPriceDto> candles, SimulationContext context,
                                                     SimulationCalculationResult calculation, Map<String, BigDecimal> fxRates) {
    if (candles.isEmpty() || (fxRates == null && context.options().purchaseFxRate() == null)) {
      return List.of();
    }
    try {
      return PurchaseDayReturns.of(candles, purchaseFx(context, calculation, fxRates), context, FxRates.ofBulk(fxRates));
    } catch (RuntimeException e) {
      log.warn("매수일별 수익률 계산 실패: {}", e.getMessage());
      return List.of();
    }
  }

  // 매수일별 산 날 환율: 실제로 산 날은 결과의 매수 환율, 매수 환율을 넣었으면 넣은 환율, 아니면 산 날 시장 환율
  private Function<LocalDate, BigDecimal> purchaseFx(SimulationContext context,
                                                     SimulationCalculationResult calculation, Map<String, BigDecimal> fxRates) {
    LocalDate tradeDate = context.purchaseData().date();
    BigDecimal manual = context.options().purchaseFxRate();
    Function<LocalDate, BigDecimal> market = FxPath.marketFromBulk(fxRates, marketDataPort.defaultFxRate());
    return date -> date.equals(tradeDate) ? calculation.purchaseFxRate() : manual != null ? manual : market.apply(date);
  }

  // 산 날 ~ 평가일 일봉(날짜순)
  private static List<OHLCPriceDto> heldCandles(SimulationContext context) {
    return context.priceMap().values().stream()
      .filter(candle -> !candle.date().isBefore(context.purchaseData().date())
        && !candle.date().isAfter(context.valuationDate()))
      .sorted(Comparator.comparing(OHLCPriceDto::date))
      .toList();
  }

  // 일봉 날짜 · 기간 끝 매도의 결제일마다 환율(조회가 실패하면 null, 기간 시세로 사고파는 요청이면 오류)
  private @Nullable Map<String, BigDecimal> bulkFxRates(List<OHLCPriceDto> candles, RunOptions options) {
    if (candles.isEmpty()) {
      return Map.of();
    }
    List<String> dates = new ArrayList<>(candles.stream().map(candle -> candle.date().toString()).toList());
    LocalDate settled = Settlement.date(candles.getLast().date());
    if (options.sellAtEnd() && !settled.isAfter(options.valuationDate())) {
      dates.add(settled.toString());
    }
    try {
      return marketDataPort.getBulkFxRates(dates);
    } catch (Exception e) {
      requireNotTradedInPeriod(options, e);
      log.warn("기간 환율 조회 실패: {}", e.getMessage());
      return null;
    }
  }

  // 일별 원화 환율: 수동 환율이거나 기간 환율 기록이 없으면 매수 · 평가일 환율을 날짜 비례로, 아니면 시장 환율
  private static Function<LocalDate, BigDecimal> fxPath(SimulationContext context, Map<String, BigDecimal> fxRates) {
    RunOptions options = context.options();
    BigDecimal purchaseFxRate = context.purchaseFxRate().rate();
    if (options.purchaseFxRate() != null || options.currentFxRate() != null
      || fxRates == null || fxRates.isEmpty()) {
      return FxPath.interpolated(context.purchaseData().date(), purchaseFxRate,
        context.valuationDate(), context.currentFxRate().rate());
    }
    return FxPath.marketFromBulk(fxRates, purchaseFxRate);
  }

  // 산 날 · 평가일 가운데 환율이 없어 기본 환율로 계산한 날
  private static List<LocalDate> defaultFxDates(SimulationContext context) {
    return java.util.stream.Stream.of(context.purchaseFxRate(), context.currentFxRate())
      .filter(FxRateDto::defaulted)
      .map(FxRateDto::date)
      .distinct()
      .sorted()
      .toList();
  }

  // 최적 매매 시점(일봉이 없거나 기간 환율을 못 받았거나 계산이 실패하면 빈 값)
  private OptimalTiming calculateOptimalTiming(List<OHLCPriceDto> ordered, Map<String, BigDecimal> fxRates) {
    if (ordered.isEmpty() || fxRates == null) {
      return OptimalTiming.empty();
    }
    try {
      return OptimalTiming.best(ordered, FxPath.marketFromBulk(fxRates, marketDataPort.defaultFxRate()));
    } catch (Exception e) {
      log.warn("최적 타이밍 계산 실패: {}", e.getMessage());
      return OptimalTiming.empty();
    }
  }

  // 백테스트 이력 저장 (userId 없으면 skip)
  private void recordSimulationHistory(SimulationRequest request, SimulationResponse response) {
    if (request.getUserId() == null) {
      return;
    }
    backtestHistoryRecorder.saveBacktestHistory(request.getUserId(), BacktestType.COMPARISON, request,
      HistoryResult.of(response));
  }


  // 매수일 5일 전 ~ 평가일 일봉(못 받으면 빈 맵이라 날짜별 조회로, 기간 시세로 사고파는 요청이면 오류)
  private Map<LocalDate, OHLCPriceDto> loadPriceMap(String symbol, LocalDate purchaseDate, RunOptions options) {
    try {
      return BacktestDataLookups.buildPriceMap(marketDataPort, symbol, purchaseDate.minusDays(5),
        options.valuationDate());
    } catch (RuntimeException e) {
      requireNotTradedInPeriod(options, e);
      log.warn("기간 시세 조회 실패, 날짜별 조회로: symbol={}, error={}", symbol, e.getMessage());
      return Map.of();
    }
  }

  // 배당 재투자 · 연말 정리는 기간 시세 · 환율 없이 계산할 수 없어 조회 실패를 오류로
  private static void requireNotTradedInPeriod(RunOptions options, Exception cause) {
    if (options.reinvestDividends() || options.yearEndHarvest()) {
      throw new BacktestException(BacktestResponse.MARKET_DATA_UNAVAILABLE, cause);
    }
  }

  // 매수 시세, 휴장일이면 평가일까지 다음 거래일(7일 안) · 다음 거래일이 없으면 직전 거래일(기간 일봉에 없을 때만 날짜별 조회)
  private OHLCPriceDto getPurchasePrice(String symbol, LocalDate purchaseDate, LocalDate valuationDate,
                                        Map<LocalDate, OHLCPriceDto> priceMap) {
    OHLCPriceDto fromRange = PriceLookup.nextFromMap(priceMap, purchaseDate, valuationDate, 7);
    if (fromRange == null) {
      fromRange = PriceLookup.fromMap(priceMap, purchaseDate, 5);
    }
    if (fromRange != null) {
      return fromRange;
    }
    OHLCPriceDto next = PriceLookup.nextAvailable(
      marketDataPort::getOHLCPrice, symbol, purchaseDate, valuationDate, 7);
    return next != null ? next : BacktestDataLookups.getHistoricalPrice(marketDataPort, symbol, purchaseDate);
  }
}
