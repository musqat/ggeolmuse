package com.muscat.backtest.domain.calculation;

import static com.muscat.backtest.Candles.candle;
import static org.assertj.core.api.Assertions.assertThat;

import com.muscat.backtest.common.enums.type.TransactionKind;
import com.muscat.backtest.domain.dto.market.DividendDto;
import com.muscat.backtest.domain.dto.market.DividendHistoryDto;
import com.muscat.backtest.domain.dto.response.Benchmark;
import com.muscat.backtest.domain.dto.response.PerformanceMetrics;
import com.muscat.backtest.domain.model.RunOptions;
import com.muscat.backtest.domain.model.StrategyTransaction;
import com.muscat.commonlib.dto.OHLCPriceDto;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("BenchmarkCalculator 그냥 들고 있었다면")
class BenchmarkCalculatorTest {

  private static final LocalDate D0 = LocalDate.of(2020, 1, 2);

  // 하루씩 이어진 종가
  private static Map<LocalDate, OHLCPriceDto> daily(String... closes) {
    Map<LocalDate, OHLCPriceDto> map = new LinkedHashMap<>();
    for (int i = 0; i < closes.length; i++) {
      map.put(D0.plusDays(i), candle(D0.plusDays(i), closes[i]));
    }
    return map;
  }

  private static StrategyTransaction trade(LocalDate date, String shares) {
    BigDecimal qty = new BigDecimal(shares);
    return StrategyTransaction.builder().kind(qty.signum() < 0 ? TransactionKind.SELL : TransactionKind.BUY)
      .date(date).actualDate(date).price(BigDecimal.TEN).shares(qty).amount(BigDecimal.ZERO)
      .fxRate(new BigDecimal("1300")).fee(BigDecimal.ZERO).trigger("t").build();
  }

  // 수수료 0.1% · 배당 세율 0.15 로 start ~ end
  private static RunOptions options(LocalDate start, LocalDate end, boolean reinvest) {
    return new RunOptions(start, end, end.plusDays(1), TradeCosts.of(new BigDecimal("0.001"), null), null, null, reinvest,
      new BigDecimal("0.15"), false, false, false);
  }

  // 배당 없이 start ~ end 를 든 기준선
  private static Benchmark held(Map<LocalDate, OHLCPriceDto> prices, List<StrategyTransaction> transactions,
                                LocalDate start, LocalDate end, PerformanceMetrics strategy) {
    return BenchmarkCalculator.of(prices, transactions, options(start, end, false), null, strategy);
  }

  private static PerformanceMetrics withCagr(String cagr) {
    return new PerformanceMetrics(new BigDecimal(cagr), null, null, null, null, null, null, null, null, null,
      List.of(), null, null, List.of());
  }

  @Test
  @DisplayName("요청 시작 뒤 첫 거래일 종가에 사서 평가일까지 든 수익률 · 최대 낙폭을 낸다")
  void buyAndHold() {
    Map<LocalDate, OHLCPriceDto> prices = daily("50", "100", "80", "120", "110", "999");

    Benchmark benchmark = held(prices, List.of(trade(D0.plusDays(1), "1")), D0.plusDays(1),
      D0.plusDays(4), null);

    assertThat(benchmark.totalReturnPercent()).isEqualByComparingTo("10.00");
    assertThat(benchmark.mdd()).isEqualByComparingTo("-20.00");
    assertThat(benchmark.excessCagr()).isNull();
  }

  @Test
  @DisplayName("시장 노출은 그날 거래까지 반영해 주식을 든 거래일 ÷ 거래일")
  void exposure() {
    // 다섯 거래일 가운데 산 날 · 다음 날만 보유(판 날은 0 주)
    List<StrategyTransaction> txs = List.of(trade(D0, "2"), trade(D0.plusDays(1), "1"), trade(D0.plusDays(2), "-3"));

    Benchmark benchmark = held(daily("100", "101", "102", "103", "104"), txs, D0, D0.plusDays(4),
      null);

    assertThat(benchmark.exposurePercent()).isEqualByComparingTo("40.00");
  }

  @Test
  @DisplayName("주말에 계획한 거래는 실제 거래일부터 보유로 센다")
  void exposureFromActualDate() {
    StrategyTransaction planned = trade(D0, "1").toBuilder().actualDate(D0.plusDays(2)).build();

    Benchmark benchmark = held(daily("100", "101", "102", "103"), List.of(planned), D0,
      D0.plusDays(3), null);

    assertThat(benchmark.exposurePercent()).isEqualByComparingTo("50.00");
  }

  @Test
  @DisplayName("초과 연수익은 전략 연평균 수익률 − 보유 연평균 수익률")
  void excessCagr() {
    Map<LocalDate, OHLCPriceDto> prices = new LinkedHashMap<>();
    prices.put(D0, candle(D0, "100"));
    prices.put(D0.plusYears(2), candle(D0.plusYears(2), "121"));

    Benchmark benchmark = held(prices, List.of(trade(D0, "1")), D0, D0.plusYears(2),
      withCagr("12.50"));

    assertThat(benchmark.cagr()).isBetween(new BigDecimal("9.90"), new BigDecimal("10.00"));
    assertThat(benchmark.excessCagr()).isEqualByComparingTo(new BigDecimal("12.50").subtract(benchmark.cagr()));
  }

  @Test
  @DisplayName("거래가 없거나 기간 안 시세가 둘보다 적으면 기준선을 내지 않는다")
  void notEnough() {
    assertThat(held(daily("100", "110"), List.of(), D0, D0.plusDays(1), null)).isNull();
    assertThat(held(daily("100", "110"), List.of(trade(D0, "1")), D0.plusDays(1), D0.plusDays(1),
      null)).isNull();
  }

  // 배당락일이 첫 거래일 · 둘째 거래일이고 이틀 뒤 지급하는 주당 10달러
  private static DividendHistoryDto tenDollars() {
    return DividendHistoryDto.of("AAPL", Stream.of(D0, D0.plusDays(1))
      .map(exDate -> new DividendDto("AAPL", exDate, exDate.plusDays(2), null, BigDecimal.TEN, "USD", "test")).toList());
  }

  @Test
  @DisplayName("첫 거래일 뒤 배당락일의 세후 배당은 현금으로 더하고 첫 거래일이 배당락일인 배당은 뺀다")
  void cashDividend() {
    Benchmark benchmark = BenchmarkCalculator.of(daily("100", "90", "80", "120"), List.of(trade(D0, "1")),
      options(D0, D0.plusDays(3), false), tenDollars(), null);

    // 100 → 98.5 → 88.5 → 128.5
    assertThat(benchmark.totalReturnPercent()).isEqualByComparingTo("28.50");
    assertThat(benchmark.mdd()).isEqualByComparingTo("-11.50");
  }

  @Test
  @DisplayName("재투자를 켜면 세후 배당만큼 지급일 종가에 주식을 더 산다")
  void reinvestedDividend() {
    Benchmark benchmark = BenchmarkCalculator.of(daily("100", "90", "80", "85", "120"), List.of(trade(D0, "1")),
      options(D0, D0.plusDays(4), true), tenDollars(), null);

    // 8.5달러로 85달러에 0.1주, 1.1주 × 120
    assertThat(benchmark.totalReturnPercent()).isEqualByComparingTo("32.00");
    assertThat(benchmark.mdd()).isEqualByComparingTo("-20.00");
  }
}
