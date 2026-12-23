package com.muscat.backtest.domain.strategy;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

import com.muscat.backtest.common.enums.type.ExecutionTiming;
import com.muscat.backtest.common.logging.BacktestLogger;
import com.muscat.backtest.domain.dto.request.ConditionalStrategyRequest;
import com.muscat.backtest.domain.dto.request.DcaStrategyRequest;
import com.muscat.backtest.domain.dto.request.MaCrossStrategyRequest;
import com.muscat.backtest.domain.mapper.ResponseMapper;
import com.muscat.backtest.domain.port.MarketDataPort;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.slf4j.MDC;

@DisplayName("전략 실행이 끝나면 사용자 · 종목 로그 컨텍스트를 남기지 않는다")
class StrategyLogContextTest {

  private static final LocalDate START = LocalDate.of(2024, 1, 1);
  private static final LocalDate END = LocalDate.of(2024, 3, 31);

  // 시세를 부를 때 로그 문맥의 작업 이름
  private String operation;

  // 어느 시세 호출이든 실패하는 포트(컨텍스트를 넣은 뒤 try 안에서 실패)
  private final MarketDataPort market = mock(MarketDataPort.class, invocation -> {
    operation = MDC.get(BacktestLogger.OPERATION);
    throw new IllegalStateException("market down");
  });
  private final ResponseMapper mapper = mock(ResponseMapper.class);
  private final Clock clock = Clock.systemDefaultZone();

  @BeforeEach
  void traceId() {
    MDC.put("traceId", "trace-1");
  }

  @AfterEach
  void clear() {
    MDC.clear();
  }

  @Test
  @DisplayName("적립식")
  void dca() {
    DCAStrategy strategy = new DCAStrategy(market, mapper, clock);

    assertCleared("STRATEGY_DCA", () -> strategy.execute(DcaStrategyRequest.builder().userId("user-1").symbol("AAPL")
      .startDate(START).endDate(END).amountPerPurchase(new BigDecimal("100000")).purchaseDay(15).build()));
  }

  @Test
  @DisplayName("조건부 매수")
  void conditional() {
    ConditionalPurchaseStrategy strategy = new ConditionalPurchaseStrategy(market, mapper, clock);

    assertCleared("STRATEGY_CONDITIONAL", () -> strategy.execute(ConditionalStrategyRequest.builder().userId("user-1").symbol("AAPL")
      .startDate(START).endDate(END).amountPerPurchase(new BigDecimal("100000")).maxPurchases(3)
      .dropPercentage(new BigDecimal("0.05")).build()));
  }

  @Test
  @DisplayName("신호 전략(이동평균 교차)")
  void signal() {
    MaCrossStrategy strategy = new MaCrossStrategy(market, mapper, clock);

    assertCleared("STRATEGY_MA_CROSS", () -> strategy.execute(MaCrossStrategyRequest.builder().userId("user-1").symbol("AAPL")
      .startDate(START).endDate(END).investmentAmount(new BigDecimal("1300000"))
      .shortWindow(2).longWindow(3).executionTiming(ExecutionTiming.SAME_DAY_CLOSE)
      .purchaseFxRate(new BigDecimal("1300")).build()));
  }

  // 시세를 부를 때 작업 이름이 있고 시세 실패까지 간 뒤 사용자 · 작업 · 종목은 빠지고 추적 ID 는 남는지
  private void assertCleared(String expectedOperation, Executable run) {
    assertThatThrownBy(run::execute).hasMessageContaining("market down");

    assertThat(operation).isEqualTo(expectedOperation);
    assertThat(MDC.get(BacktestLogger.USER_ID)).isNull();
    assertThat(MDC.get(BacktestLogger.OPERATION)).isNull();
    assertThat(MDC.get(BacktestLogger.SYMBOL)).isNull();
    assertThat(MDC.get("traceId")).isEqualTo("trace-1");
  }
}
