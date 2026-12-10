package com.muscat.backtest.domain.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.muscat.backtest.common.enums.type.BacktestMode;
import com.muscat.backtest.common.enums.type.BacktestType;
import com.muscat.backtest.domain.dto.response.BacktestStatsResponse;
import com.muscat.backtest.domain.dto.response.BacktestStatsResponse.ModeSymbol;
import com.muscat.backtest.domain.dto.response.BacktestStatsResponse.Ranked;
import com.muscat.backtest.domain.entity.BacktestHistory;
import com.muscat.backtest.domain.repository.BacktestHistoryRepository;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

// 운영과 같은 Postgres 이력 표에서 종목 · 모드 순위 세기
@SpringBootTest
@ActiveProfiles("test")
@Testcontainers
@DisplayName("백테스트 통계")
class BacktestStatsServiceIT {

  @Container
  @ServiceConnection
  static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:15-alpine");

  @Autowired
  private BacktestStatsService backtestStatsService;

  @Autowired
  private BacktestHistoryRepository backtestHistoryRepository;

  @Autowired
  private JdbcTemplate jdbcTemplate;

  @BeforeEach
  void clean() {
    backtestHistoryRepository.deleteAll();
  }

  private BacktestHistory saved(BacktestMode mode, String params) {
    return backtestHistoryRepository.saveAndFlush(BacktestHistory.builder().userId("user-1")
      .backtestType(BacktestType.STRATEGY_SIMULATION).backtestMode(mode).requestParams(params).fxRateMode("auto")
      .build());
  }

  @Test
  @DisplayName("단일 · 여러 종목 · 포트폴리오 요청의 종목을 실행마다 한 번씩 세고 신호 종목은 뺀다")
  void countsSymbolsPerRun() {
    saved(BacktestMode.DCA, "{\"symbol\":\"aapl\"}");
    saved(BacktestMode.MA_CROSS, "{\"symbol\":\"AAPL\",\"signalSymbol\":\"QQQ\"}");
    saved(BacktestMode.SYMBOL_COMPARISON, "{\"symbols\":[\"TSLA\",\"AAPL\",\"TSLA\"]}");
    saved(BacktestMode.PORTFOLIO, "{\"assets\":[{\"symbol\":\"SPY\"},{\"symbol\":\"TSLA\"}]}");

    BacktestStatsResponse stats = backtestStatsService.stats(90);

    assertThat(stats.runs()).isEqualTo(4);
    assertThat(stats.symbols()).containsExactly(new Ranked("AAPL", 3), new Ranked("TSLA", 2), new Ranked("SPY", 1));
    assertThat(stats.modes()).containsExactly(new Ranked("DCA", 1), new Ranked("MA_CROSS", 1),
      new Ranked("PORTFOLIO", 1), new Ranked("SYMBOL_COMPARISON", 1));
    assertThat(stats.modeSymbols()).startsWith(new ModeSymbol("DCA", "AAPL", 1), new ModeSymbol("MA_CROSS", "AAPL", 1));
  }

  @Test
  @DisplayName("모드가 빈 옛 기록은 종목만 세고, 읽지 못하는 요청 값은 실행 수에만 들어간다")
  void oldAndBrokenRows() {
    saved(null, "{\"symbol\":\"NVDA\"}");
    saved(BacktestMode.SIMPLE, "not json");

    BacktestStatsResponse stats = backtestStatsService.stats(90);

    assertThat(stats.runs()).isEqualTo(2);
    assertThat(stats.symbols()).containsExactly(new Ranked("NVDA", 1));
    assertThat(stats.modes()).containsExactly(new Ranked("SIMPLE", 1));
    assertThat(stats.modeSymbols()).isEmpty();
  }

  @Test
  @DisplayName("기간 밖 실행은 빼고 순위는 상위 10 까지")
  void periodAndTop() {
    BacktestHistory old = saved(BacktestMode.DCA, "{\"symbol\":\"OLD\"}");
    jdbcTemplate.update("UPDATE backtest_history SET created_at = created_at - INTERVAL '40' DAY WHERE id = ?",
      old.getId());
    IntStream.range(0, 12).forEach(i -> saved(BacktestMode.SIMPLE, "{\"symbol\":\"S" + (char) ('A' + i) + "\"}"));

    BacktestStatsResponse stats = backtestStatsService.stats(30);

    assertThat(stats.runs()).isEqualTo(12);
    assertThat(stats.symbols()).hasSize(BacktestStatsService.TOP).extracting(Ranked::key).doesNotContain("OLD");
    assertThat(backtestStatsService.stats(90).symbols()).extracting(Ranked::key).contains("OLD");
  }
}
