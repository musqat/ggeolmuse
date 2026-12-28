package com.muscat.backtest.domain.service.support;

import com.muscat.backtest.domain.dto.response.SellToday;
import com.muscat.backtest.domain.dto.response.YearEndComparison;
import com.muscat.backtest.domain.engine.IndexRun;
import com.muscat.backtest.domain.engine.SellTodayCalculator;
import com.muscat.backtest.domain.engine.SoldRun;
import com.muscat.backtest.domain.model.RunOptions;
import com.muscat.backtest.domain.port.MarketDataPort;
import java.util.function.Function;
import lombok.extern.slf4j.Slf4j;
import org.jspecify.annotations.Nullable;

// 모두 판 실행에 같은 조건의 지수 실행을 더한 결과(지수 시세를 못 받으면 지수 없이)
@Slf4j
public final class SellTodayReporter {

  private SellTodayReporter() {
  }

  // runOf 는 연말마다 공제를 채우는지 받아 모두 판 실행을 냄(양도세를 켜고 2년 이상이면 반대쪽도 돌려 비교, 산 것이 없으면 null)
  public static @Nullable SellToday of(MarketDataPort market, RunOptions options,
                                       Function<Boolean, @Nullable SoldRun> runOf) {
    SoldRun run = runOf.apply(options.yearEndHarvest());
    if (run == null) {
      return null;
    }
    return SellTodayCalculator.of(run, index(market, options, run), yearEnd(options, run, runOf), options.costs());
  }

  private static @Nullable YearEndComparison yearEnd(RunOptions options, SoldRun run,
                                           Function<Boolean, @Nullable SoldRun> runOf) {
    SoldRun other = options.comparesYearEnd() ? runOf.apply(!options.yearEndHarvest()) : null;
    if (other == null) {
      return null;
    }
    return options.yearEndHarvest()
      ? SellTodayCalculator.yearEnd(other, run, options.costs())
      : SellTodayCalculator.yearEnd(run, other, options.costs());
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
