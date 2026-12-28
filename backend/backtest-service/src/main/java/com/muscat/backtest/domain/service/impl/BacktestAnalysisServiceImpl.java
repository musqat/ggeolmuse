package com.muscat.backtest.domain.service.impl;

import com.muscat.backtest.common.enums.response.BacktestResponse;
import com.muscat.backtest.common.enums.type.BacktestType;
import com.muscat.backtest.common.enums.type.StrategyType;
import com.muscat.backtest.common.exception.BacktestException;
import com.muscat.backtest.domain.calculation.ComparisonCalculationResult;
import com.muscat.backtest.domain.calculation.ComparisonCalculator;
import com.muscat.backtest.domain.calculation.PortfolioCalculator;
import com.muscat.backtest.domain.dto.request.BaseComparisonRequest;
import com.muscat.backtest.domain.dto.request.ConditionalStrategyRequest;
import com.muscat.backtest.domain.dto.request.DcaStrategyRequest;
import com.muscat.backtest.domain.dto.request.MaBandStrategyRequest;
import com.muscat.backtest.domain.dto.request.MaCrossStrategyRequest;
import com.muscat.backtest.domain.dto.request.PortfolioAsset;
import com.muscat.backtest.domain.dto.request.PortfolioRequest;
import com.muscat.backtest.domain.dto.request.SimulationRequest;
import com.muscat.backtest.domain.dto.request.StrategyComparisonRequest;
import com.muscat.backtest.domain.dto.request.StrategyRequest;
import com.muscat.backtest.domain.dto.request.SymbolComparisonRequest;
import com.muscat.backtest.domain.dto.response.ComparisonResponse;
import com.muscat.backtest.domain.dto.response.PortfolioResponse;
import com.muscat.backtest.domain.dto.response.SellToday;
import com.muscat.backtest.domain.dto.response.SimulationResponse;
import com.muscat.backtest.domain.dto.response.StrategyResponse;
import com.muscat.backtest.domain.engine.PortfolioEngine;
import com.muscat.backtest.domain.engine.SoldRun;
import com.muscat.backtest.domain.engine.YearEndHarvest;
import com.muscat.backtest.domain.mapper.ComparisonRequestMapper;
import com.muscat.backtest.domain.mapper.ResponseMapper;
import com.muscat.backtest.domain.model.ComparisonItem;
import com.muscat.backtest.domain.model.RunOptions;
import com.muscat.backtest.domain.model.StrategyParameter;
import com.muscat.backtest.domain.port.MarketDataPort;
import com.muscat.backtest.domain.service.BacktestAnalysisService;
import com.muscat.backtest.domain.service.TradingSimulationService;
import com.muscat.backtest.domain.service.support.BacktestHistoryRecorder;
import com.muscat.backtest.domain.service.support.HistoryResult;
import com.muscat.backtest.domain.service.support.RunMarketData;
import com.muscat.backtest.domain.service.support.SellTodayReporter;
import com.muscat.backtest.domain.strategy.InvestmentStrategy;
import com.muscat.backtest.domain.validation.BacktestRequestValidator;
import com.muscat.backtest.domain.validation.PortfolioRequestValidator;
import com.muscat.backtest.domain.validation.RoundLimit;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.extern.slf4j.Slf4j;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;

@Service
@Slf4j
public class BacktestAnalysisServiceImpl implements BacktestAnalysisService {

  private final TradingSimulationService tradingSimulationService;
  private final Map<StrategyType, InvestmentStrategy> strategyMap;
  private final MarketDataPort marketDataPort;
  private final ResponseMapper responseMapper;
  private final BacktestHistoryRecorder backtestHistoryRecorder;
  private final PortfolioEngine portfolioEngine;
  private final Clock clock;

  public BacktestAnalysisServiceImpl(TradingSimulationService tradingSimulationService,
                                     List<InvestmentStrategy> strategies, MarketDataPort marketDataPort,
                                     ResponseMapper responseMapper,
                                     BacktestHistoryRecorder backtestHistoryRecorder, PortfolioEngine portfolioEngine,
                                     Clock clock) {
    this.tradingSimulationService = tradingSimulationService;
    this.marketDataPort = marketDataPort;
    this.clock = clock;
    this.responseMapper = responseMapper;
    this.backtestHistoryRecorder = backtestHistoryRecorder;
    this.portfolioEngine = portfolioEngine;
    this.strategyMap = strategies.stream()
      .collect(Collectors.toMap(InvestmentStrategy::getStrategyType, Function.identity()));
  }

  @Override
  public StrategyResponse runDcaStrategy(DcaStrategyRequest request) {
    return runStrategy("DCA", request);
  }

  @Override
  public StrategyResponse runConditionalStrategy(ConditionalStrategyRequest request) {
    return runStrategy("조건부 매수", request);
  }

  @Override
  public StrategyResponse runMaCrossStrategy(MaCrossStrategyRequest request) {
    return runStrategy("이동평균 교차", request);
  }

  @Override
  public StrategyResponse runMaBandStrategy(MaBandStrategyRequest request) {
    return runStrategy("이동평균 밴드", request);
  }

  // 요청 검사 → 엔진 → 결과 계산 · 연말 정리 비교, 이력은 투자 전략 시뮬레이션으로 요청 JSON 저장
  @Override
  public PortfolioResponse runPortfolio(PortfolioRequest request) {
    long startTime = System.currentTimeMillis();
    PortfolioRequestValidator.validate(request, LocalDate.now(clock));
    log.info("포트폴리오 백테스팅 시작: {}개 종목 · {} ~ {}", request.getAssets().size(), request.getStartDate(),
      request.getEndDate());
    // 이동평균 · 밴드 줄의 빈 체결 시점을 정한 값으로(실행 뒤 저장하는 이력에도 그 값)
    request.setAssets(request.getAssets().stream().map(PortfolioAsset::withResolvedTiming).toList());
    RunMarketData market = new RunMarketData(marketDataPort);
    PortfolioEngine engine = portfolioEngine.withMarket(market);
    PortfolioEngine.Result result = engine.run(request);
    PortfolioResponse response = compareYearEnd(engine, request, PortfolioCalculator.of(request, result)).toBuilder()
      .sellToday(sellToday(market, engine, request, result))
      .build();
    backtestHistoryRecorder.saveBacktestHistory(request.getUserId(), BacktestType.STRATEGY_SIMULATION, request,
      HistoryResult.of(response));
    log.info("포트폴리오 백테스팅 완료: {}개 종목, 수익률={}%, 실행시간={}ms", request.getAssets().size(),
      response.totalReturnPercent(), System.currentTimeMillis() - startTime);
    return response;
  }

  // 기간 끝에 모두 파는 요청이면 그 결과로, 아니면 파는 사본을 돌려 낸 손에 쥐는 돈
  private @Nullable SellToday sellToday(RunMarketData market, PortfolioEngine engine, PortfolioRequest request,
                                        PortfolioEngine.Result result) {
    RunOptions options = RunOptions.of(request, LocalDate.now(clock));
    PortfolioRequest sold = request.yearEndVariant(options.yearEndHarvest());
    PortfolioEngine.Result soldResult = options.sellAtEnd() ? result : engine.run(sold);
    return SellTodayReporter.of(market, options,
      SoldRun.of(PortfolioCalculator.of(sold, soldResult), soldResult.dividends()));
  }

  // 포트폴리오 사본 요청으로 연말 정리 비교를 더한 결과
  private PortfolioResponse compareYearEnd(PortfolioEngine engine, PortfolioRequest request, PortfolioResponse response) {
    RunOptions options = RunOptions.of(request, LocalDate.now(clock));
    if (!options.comparesHarvest()) {
      return response;
    }
    return response.toBuilder()
      .capitalGainsTax(response.capitalGainsTax().withHarvestComparison(YearEndHarvest.comparison(
        options.sellAtEnd(), response.capitalGainsTax().totalTaxKrw(),
        harvest -> portfolioTax(engine, request.yearEndVariant(harvest)))))
      .build();
  }

  // 사본 요청을 엔진에 다시 돌린 양도세 합
  private static BigDecimal portfolioTax(PortfolioEngine engine, PortfolioRequest variant) {
    return PortfolioCalculator.of(variant, engine.run(variant)).capitalGainsTax().totalTaxKrw();
  }

  // 전략 실행 · 연말 정리 비교 · 이력 저장과 걸린 시간 로그
  private StrategyResponse runStrategy(String label, StrategyRequest request) {
    long startTime = System.currentTimeMillis();
    log.info("{} 전략 백테스팅 시작: symbol={}", label, request.getSymbol());
    try {
      RunMarketData market = new RunMarketData(marketDataPort);
      Map<StrategyType, InvestmentStrategy> strategies = runStrategies(market);
      StrategyResponse result = execute(strategies, request);
      compareYearEnd(strategies, request, result);
      result.setSellToday(sellToday(market, strategies, request, result));
      backtestHistoryRecorder.saveBacktestHistory(request.getUserId(), BacktestType.STRATEGY_SIMULATION, request,
        HistoryResult.of(result));
      log.info("{} 전략 백테스팅 완료: 수익률={}%, 실행시간={}ms",
        label, result.getTotalReturnPercent(), System.currentTimeMillis() - startTime);
      return result;
    } catch (RuntimeException e) {
      log.error("{} 전략 백테스팅 실패: error={}, 실행시간={}ms",
        label, e.getMessage(), System.currentTimeMillis() - startTime);
      throw e;
    }
  }

  // 기간 끝에 모두 파는 요청이면 그 결과로, 아니면 파는 사본을 돌려 낸 손에 쥐는 돈
  private @Nullable SellToday sellToday(RunMarketData market, Map<StrategyType, InvestmentStrategy> strategies,
                                        StrategyRequest request, StrategyResponse result) {
    RunOptions options = RunOptions.of(request, LocalDate.now(clock));
    StrategyResponse sold = options.sellAtEnd()
      ? result
      : execute(strategies, request.yearEndVariant(options.yearEndHarvest()));
    return SellTodayReporter.of(market, options, SoldRun.of(sold, options));
  }

  // 연말 정리를 켠 2년 이상 결과에 기간 끝에 한 번에 판 양도세와 연말 정리하고 기간 끝에 판 양도세 비교를 더함
  private void compareYearEnd(Map<StrategyType, InvestmentStrategy> strategies, StrategyRequest request,
                              StrategyResponse result) {
    RunOptions options = RunOptions.of(request, LocalDate.now(clock));
    if (!options.comparesHarvest()) {
      return;
    }
    result.setCapitalGainsTax(result.getCapitalGainsTax().withHarvestComparison(YearEndHarvest.comparison(
      options.sellAtEnd(), result.getCapitalGainsTax().totalTaxKrw(),
      harvest -> execute(strategies, request.yearEndVariant(harvest)).getCapitalGainsTax().totalTaxKrw())));
  }

  // 여러 종목의 동일 기간 투자 성과를 비교 분석(같은 종목은 한 번만)
  @Override
  public ComparisonResponse compareSymbols(SymbolComparisonRequest request) {
    log.info("종목 비교 분석 시작: symbols={}", request.getSymbols());
    request.getSymbols().forEach(BacktestRequestValidator::requireTradable);
    BacktestRequestValidator.requireDateRange(request.getStartDate(), request.getEndDate());
    BacktestRequestValidator.requirePurchased(request.getStartDate(), LocalDate.now(clock));
    TradingSimulationService simulations = tradingSimulationService.withMarket(new RunMarketData(marketDataPort));

    List<String> skipped = new ArrayList<>();
    List<ComparisonItem> items = collectComparisonItems(
      request.getSymbols().stream().distinct().toList(),
      symbol -> {
        SimulationRequest simulationRequest = ComparisonRequestMapper.symbolSimulation(request, symbol);
        SimulationResponse result = simulations.runSimulation(simulationRequest, false);
        return responseMapper.toComparisonItemFromSimulation(result, symbol);
      },
      (symbol, e) -> {
        log.warn("종목 {} 시뮬레이션 실패: {}", symbol, e.getMessage());
        skipped.add(symbol);
      }
    );

    return buildComparisonResponse(request, items, skipped, BacktestResponse.ALL_SYMBOLS_DATA_NOT_FOUND);
  }

  // 동일 종목의 투자 전략별 성과 비교 분석
  @Override
  public ComparisonResponse compareStrategies(StrategyComparisonRequest request) {
    log.info("전략 비교 분석 시작: {} - {}개 전략", request.getSymbol(),
      request.getStrategies() != null ? request.getStrategies().size() : 0);
    BacktestRequestValidator.requireTradable(request.getSymbol());
    BacktestRequestValidator.requireDateRange(request.getStartDate(), request.getEndDate());
    requirePurchasesInPeriod(request);
    RoundLimit.requireComparison(roundChips(request), LocalDate.now(clock));

    RunMarketData run = new RunMarketData(marketDataPort);
    TradingSimulationService simulations = tradingSimulationService.withMarket(run);
    Map<StrategyType, InvestmentStrategy> strategies = runStrategies(run);
    List<String> skipped = new ArrayList<>();
    List<ComparisonItem> items = collectComparisonItems(
      request.getStrategies(),
      strategyConfig -> buildStrategyComparisonItem(simulations, strategies, request, strategyConfig),
      (strategyConfig, e) -> {
        log.warn("전략 {} 실행 실패: {}", nameOf(strategyConfig), e.getMessage());
        skipped.add(nameOf(strategyConfig));
      }
    );

    return buildComparisonResponse(request, items, skipped, BacktestResponse.ALL_STRATEGIES_FAILED);
  }

  // 적립식 칩 첫 매수일 · 단순 칩 매수일이 기간 밖이면 어느 전략도 돌리기 전에 비교 전체를 막음
  private static void requirePurchasesInPeriod(StrategyComparisonRequest request) {
    for (StrategyParameter strategy : request.getStrategies()) {
      if (strategy.getStrategyType() == StrategyType.DCA) {
        BacktestRequestValidator.requireFirstPurchaseInPeriod(strategy.getFirstPurchaseDate(),
          request.getStartDate(), request.getEndDate());
      } else if (strategy.getStrategyType() == StrategyType.SIMPLE) {
        BacktestRequestValidator.requirePurchaseInPeriod(strategy.getPurchaseDate(),
          request.getStartDate(), request.getEndDate());
      }
    }
  }

  // 회차 일정이 있는 칩(적립식 · 조건부)의 전략 요청
  private static List<StrategyRequest> roundChips(StrategyComparisonRequest request) {
    return request.getStrategies().stream()
      .filter(strategy -> strategy.getStrategyType() == StrategyType.DCA
        || strategy.getStrategyType() == StrategyType.CONDITIONAL_PURCHASE)
      .map(strategy -> ComparisonRequestMapper.strategyRequest(request, strategy))
      .toList();
  }

  // 요청 하나 동안 쓸 전략(네 전략이 한 번 받은 시세 · 환율 · 배당을 같이 씀)
  private Map<StrategyType, InvestmentStrategy> runStrategies(RunMarketData run) {
    Map<StrategyType, InvestmentStrategy> strategies = new EnumMap<>(StrategyType.class);
    strategyMap.forEach((type, strategy) -> strategies.put(type, strategy.withMarket(run)));
    return strategies;
  }

  // 요청의 전략 타입에 맞는 전략으로 실행
  private static StrategyResponse execute(Map<StrategyType, InvestmentStrategy> strategies, StrategyRequest request) {
    InvestmentStrategy strategy = strategies.get(request.getStrategyType());
    if (strategy == null) {
      throw new BacktestException(BacktestResponse.STRATEGY_TYPE_MISMATCH);
    }
    return strategy.execute(request);
  }

  private ComparisonResponse buildComparisonResponse(BaseComparisonRequest request,
                                                     List<ComparisonItem> items, List<String> skipped,
                                                     BacktestResponse emptyCode) {
    if (items.isEmpty()) {
      throw new BacktestException(emptyCode);
    }

    ComparisonCalculationResult calculation = ComparisonCalculator.calculate(items);
    ComparisonResponse response = responseMapper.toComparisonResponse(request, items, calculation);
    response.setSkipped(skipped);
    recordComparisonHistory(request, calculation.getBestPerformer());
    log.info("비교 분석 완료: 성공 {}개, 계산 못 함 {}개", items.size(), skipped.size());
    return response;
  }

  private ComparisonItem buildStrategyComparisonItem(TradingSimulationService simulations,
                                                     Map<StrategyType, InvestmentStrategy> strategies,
                                                     StrategyComparisonRequest request,
                                                     StrategyParameter strategyConfig) {
    StrategyType strategyType = strategyConfig.getStrategyType();
    String strategyName = nameOf(strategyConfig);

    if (strategyType == StrategyType.SIMPLE) {
      SimulationRequest simulationRequest = ComparisonRequestMapper.simpleSimulation(request, strategyConfig);

      SimulationResponse result = simulations.runSimulation(simulationRequest, false);
      return responseMapper.toComparisonItemFromSimulation(result, strategyName);
    }

    StrategyResponse result = execute(strategies, ComparisonRequestMapper.strategyRequest(request, strategyConfig));
    return responseMapper.toComparisonItemFromStrategy(result, strategyName);
  }

  // 칩 이름, 없으면 전략 타입
  private static String nameOf(StrategyParameter strategy) {
    if (strategy.getName() != null) {
      return strategy.getName();
    }
    return strategy.getStrategyType() != null ? strategy.getStrategyType().name() : "UNKNOWN";
  }

  private <T> List<ComparisonItem> collectComparisonItems(List<T> sources,
                                                          Function<T, ComparisonItem> itemProvider, BiConsumer<T, Exception> errorHandler) {
    List<ComparisonItem> items = new ArrayList<>();
    for (T source : sources) {
      try {
        ComparisonItem item = itemProvider.apply(source);
        if (item != null) {
          items.add(item);
        }
      } catch (BacktestException e) {
        // 시세 서비스 장애는 남은 항목도 같은 결과라 비교 전체를 그 오류로 끝냄
        if (e.getCode() == BacktestResponse.MARKET_DATA_UNAVAILABLE) {
          throw e;
        }
        errorHandler.accept(source, e);
      } catch (Exception e) {
        errorHandler.accept(source, e);
      }
    }
    return items;
  }

  // 응답에서 세부를 지우기 전의 가장 좋은 항목으로 남기는 비교 이력
  private void recordComparisonHistory(BaseComparisonRequest request, @Nullable ComparisonItem best) {
    if (request.getUserId() == null) {
      return;
    }
    backtestHistoryRecorder.saveBacktestHistory(request.getUserId(), BacktestType.COMPARISON, request,
      HistoryResult.of(best));
  }

}
