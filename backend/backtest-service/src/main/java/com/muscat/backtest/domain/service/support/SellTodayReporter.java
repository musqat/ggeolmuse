package com.muscat.backtest.domain.service.support;

import com.muscat.backtest.domain.dto.response.SellToday;
import com.muscat.backtest.domain.engine.IndexRun;
import com.muscat.backtest.domain.engine.SellTodayCalculator;
import com.muscat.backtest.domain.engine.SoldRun;
import com.muscat.backtest.domain.model.RunOptions;
import com.muscat.backtest.domain.port.MarketDataPort;
import lombok.extern.slf4j.Slf4j;
import org.jspecify.annotations.Nullable;

// 모두 판 실행에 같은 조건의 지수 실행을 더한 결과(지수 시세를 못 받으면 지수 없이)
@Slf4j
public final class SellTodayReporter {

  private SellTodayReporter() {
  }

  // 산 것이 없으면 null
  public static @Nullable SellToday of(MarketDataPort market, RunOptions options, @Nullable SoldRun run) {
    return run == null ? null : SellTodayCalculator.of(run, index(market, options, run), options.costs());
  }

  private static @Nullable SoldRun index(MarketDataPort market, RunOptions options, SoldRun run) {
    try {
      return IndexRun.of(market, options, run.deposits());
    } catch (RuntimeException e) {
      log.warn("지수 결과 계산 실패, 지수 없이 냄: {}", e.getMessage());
      return null;
    }
  }
}
