package com.muscat.backtest.domain.strategy;

import com.muscat.backtest.common.enums.response.BacktestResponse;
import com.muscat.backtest.common.exception.BacktestException;
import com.muscat.backtest.common.logging.BacktestLogger;
import com.muscat.backtest.domain.calculation.BenchmarkCalculator;
import com.muscat.backtest.domain.calculation.TradeStatsCalculator;
import com.muscat.backtest.domain.dto.request.StrategyRequest;
import com.muscat.backtest.domain.dto.response.StrategyResponse;
import com.muscat.backtest.domain.engine.CapitalGainsTaxPayer;
import com.muscat.backtest.domain.engine.StrategyFinalizer;
import com.muscat.backtest.domain.mapper.ResponseMapper;
import com.muscat.backtest.domain.model.RunOptions;
import com.muscat.backtest.domain.port.MarketDataPort;
import java.time.Clock;
import java.time.LocalDate;
import lombok.extern.slf4j.Slf4j;

// 한 종목 전략의 공통 순서: 요청 검사 → 로그 문맥 → 매매 → 마무리 → 응답
@Slf4j
final class StrategyRunner {

  private StrategyRunner() {}

  static <R extends StrategyRequest> StrategyResponse run(StrategyRule<R> rule, StrategyRequest received,
                                                          MarketDataPort marketData, ResponseMapper responseMapper,
                                                          Clock clock) {
    // null 은 prepare 가 막음
    if (received != null && !rule.requestType().isInstance(received)) {
      throw new BacktestException(BacktestResponse.STRATEGY_TYPE_MISMATCH);
    }
    R request = rule.requestType().cast(received);
    rule.prepare(request);

    BacktestLogger.setStrategyContext(request.getUserId(), rule.logContext(), request.getSymbol());
    try {
      RunOptions options = RunOptions.of(request, LocalDate.now(clock));
      if (!options.valuationDate().equals(request.getEndDate())) {
        log.info("종료일이 미래로 설정되어 오늘 날짜로 조정: {} -> {}", request.getEndDate(), options.valuationDate());
      }
      CapitalGainsTaxPayer taxPayer = new CapitalGainsTaxPayer(options.capitalGainsTax());
      StrategyPurchases trades = rule.trade(request, options, taxPayer);
      StrategyFinalizer.Result finalized = StrategyFinalizer.run(marketData, request.getSymbol(),
        rule.harvestsWhileTrading(request) ? options.withoutHarvest() : options, rule.waitingKrw(request),
        trades.transactions(), trades.priceMap(), trades.dailyFx());
      log.info("{} 전략 실행 완료: {} - 거래 {}건, 수익률 {}%", rule.label(), request.getSymbol(),
        finalized.transactions().size(), finalized.calculation().getTotalReturnPercent());

      StrategyResponse response = finalized.fill(responseMapper.toStrategyResponse(request, finalized.transactions(),
        finalized.calculation(), finalized.currentPrice(), trades.skippedRounds()));
      response.setSkippedSpan(trades.skippedSpan());
      response.setSignalChart(trades.signalChart());
      response.setCapitalGainsTax(options.capitalGainsTax() ? finalized.capitalGainsTax(taxPayer.payments()) : null);
      if (rule.showsTradeStats()) {
        response.setTradeStats(TradeStatsCalculator.of(finalized.transactions(), options.start(), options.valuationDate()));
        response.setBenchmark(BenchmarkCalculator.of(trades.priceMap(), finalized.transactions(), options.start(),
          options.valuationDate(), finalized.performance().metricsUsd()));
      }
      return response;
    } finally {
      BacktestLogger.clearContext();
    }
  }
}
