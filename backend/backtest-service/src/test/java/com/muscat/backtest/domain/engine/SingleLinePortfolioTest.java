package com.muscat.backtest.domain.engine;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.mockito.Mockito.mock;

import com.muscat.backtest.CandleMarket;
import com.muscat.backtest.Candles;
import com.muscat.backtest.common.enums.type.ExecutionTiming;
import com.muscat.backtest.common.enums.type.PeriodEnd;
import com.muscat.backtest.common.enums.type.PortfolioStrategyType;
import com.muscat.backtest.domain.calculation.PortfolioCalculator;
import com.muscat.backtest.domain.dto.market.DividendDto;
import com.muscat.backtest.domain.dto.request.DcaStrategyRequest;
import com.muscat.backtest.domain.dto.request.MaBandStrategyRequest;
import com.muscat.backtest.domain.dto.request.MaCrossStrategyRequest;
import com.muscat.backtest.domain.dto.request.PortfolioAsset;
import com.muscat.backtest.domain.dto.request.PortfolioRequest;
import com.muscat.backtest.domain.dto.request.PortfolioStrategy;
import com.muscat.backtest.domain.dto.request.RequestOptions;
import com.muscat.backtest.domain.dto.request.SimulationRequest;
import com.muscat.backtest.domain.dto.request.StrategyRequest;
import com.muscat.backtest.domain.dto.response.CapitalGainsTax;
import com.muscat.backtest.domain.dto.response.DailyValue;
import com.muscat.backtest.domain.dto.response.PerformanceMetrics;
import com.muscat.backtest.domain.dto.response.PortfolioResponse;
import com.muscat.backtest.domain.dto.response.SimulationResponse;
import com.muscat.backtest.domain.dto.response.StrategyResponse;
import com.muscat.backtest.domain.mapper.ResponseMapper;
import com.muscat.backtest.domain.port.MarketDataPort;
import com.muscat.backtest.domain.service.impl.TradingSimulationServiceImpl;
import com.muscat.backtest.domain.service.support.BacktestHistoryRecorder;
import com.muscat.backtest.domain.strategy.DCAStrategy;
import com.muscat.backtest.domain.strategy.InvestmentStrategy;
import com.muscat.backtest.domain.strategy.MaBandStrategy;
import com.muscat.backtest.domain.strategy.MaCrossStrategy;
import com.muscat.commonlib.dto.OHLCPriceDto;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import org.assertj.core.data.Offset;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

@DisplayName("한 종목 백테스트와 같은 조건의 줄 하나짜리 포트폴리오가 같은 값인지")
class SingleLinePortfolioTest {

  private static final Clock CLOCK = Clock.fixed(LocalDate.of(2025, 1, 6).atStartOfDay().toInstant(ZoneOffset.UTC), ZoneOffset.UTC);
  private static final LocalDate START = LocalDate.of(2021, 1, 4);
  private static final LocalDate END = LocalDate.of(2023, 12, 31);
  private static final BigDecimal WON = new BigDecimal("20000000");
  private static final ResponseMapper MAPPER = new ResponseMapper();

  // 단순 매수는 평가액을 반올림하지 않은 달러로, 포트폴리오는 거래마다 두 자리로 반올림한 달러로 세서 생기는 차이
  private static final Offset<BigDecimal> KRW = within(new BigDecimal("50"));
  private static final Offset<BigDecimal> USD = within(new BigDecimal("0.05"));
  private static final Offset<BigDecimal> PERCENT = within(new BigDecimal("0.01"));

  // 어느 쪽 결과든 견줄 값
  private record Outcome(BigDecimal investedKrw, BigDecimal totalAssetKrw, BigDecimal returnPercent, @Nullable CapitalGainsTax tax,
                         List<DailyValue> days, PerformanceMetrics krw, PerformanceMetrics usd) {

    private static Outcome of(SimulationResponse one) {
      return new Outcome(one.getInvestmentAmount(), one.getTotalAssetKrw(), one.getTotalReturnPercent(),
        one.getCapitalGainsTax(), one.getDailyValues(), one.getMetricsKrw(), one.getMetricsUsd());
    }

    private static Outcome of(StrategyResponse one) {
      return new Outcome(one.getTotalInvested(), one.getTotalAssetKrw(), one.getTotalReturnPercent(),
        one.getCapitalGainsTax(), one.getDailyValues(), one.getMetricsKrw(), one.getMetricsUsd());
    }

    private static Outcome of(PortfolioResponse portfolio) {
      return new Outcome(portfolio.totalInvestedKrw(), portfolio.totalAssetKrw(), portfolio.totalReturnPercent(),
        portfolio.capitalGainsTax(), portfolio.dailyValues(), portfolio.metricsKrw(), portfolio.metricsUsd());
    }
  }

  // 물결치며 오르는 시세와 환율, 배당이 있으면 63거래일마다 주당 0.9달러
  private static MarketDataPort market(boolean dividends) {
    List<OHLCPriceDto> candles = new ArrayList<>();
    List<DividendDto> paid = new ArrayList<>();
    for (LocalDate day = START.minusYears(1); day.isBefore(END); day = day.plusDays(1)) {
      if (day.getDayOfWeek().getValue() >= 6) {
        continue;
      }
      int i = candles.size();
      double close = 100 + 20 * Math.sin(i / 40.0) + i * 0.1;
      candles.add(Candles.openClose("KO", day, twoDigits(close * (1 + 0.004 * Math.cos(i))).toPlainString(),
        twoDigits(close).toPlainString()));
      if (dividends && i % 63 == 40) {
        paid.add(new DividendDto("KO", day, day.plusDays(14), null, new BigDecimal("0.9"), "USD", "test"));
      }
    }
    return new CandleMarket(candles, paid, day -> twoDigits(1300 + 60 * Math.sin(day.toEpochDay() / 90.0)));
  }

  private static BigDecimal twoDigits(double value) {
    return BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP);
  }

  private static final BigDecimal FEE_RATE = new BigDecimal("0.0025");
  private static final BigDecimal SLIPPAGE_RATE = new BigDecimal("0.001");

  // 조건 글에 있는 선택
  private static <B extends RequestOptions.RequestOptionsBuilder<?, ?>> B options(B request, String condition) {
    request.tradingFeeRate(FEE_RATE).slippageRate(SLIPPAGE_RATE).reinvestDividends(condition.contains("재투자"))
      .capitalGainsTax(condition.contains("양도세")).yearEndHarvest(condition.contains("연말 정리"))
      .periodEnd(periodEnd(condition)).purchaseFxRate(purchaseFx(condition));
    return request;
  }

  private static PeriodEnd periodEnd(String condition) {
    return condition.contains("끝 매도") ? PeriodEnd.SELL_AT_END : PeriodEnd.HOLD;
  }

  private static @Nullable BigDecimal purchaseFx(String condition) {
    return condition.contains("매수 환율") ? new BigDecimal("1200") : null;
  }

  private static ExecutionTiming timing(String strategy) {
    return strategy.endsWith("종가") ? ExecutionTiming.SAME_DAY_CLOSE : ExecutionTiming.NEXT_DAY_OPEN;
  }

  private static Outcome single(MarketDataPort market, String strategy, String condition) {
    if (strategy.equals("단순")) {
      return Outcome.of(new TradingSimulationServiceImpl(market, MAPPER, mock(BacktestHistoryRecorder.class), CLOCK)
        .runSimulation(options(SimulationRequest.builder(), condition).symbol("KO").purchaseDate(START).saleDate(END)
          .investmentAmount(WON).build()));
    }
    InvestmentStrategy runner = switch (strategy.split(" ")[0]) {
      case "적립식" -> new DCAStrategy(market, MAPPER, CLOCK);
      case "교차" -> new MaCrossStrategy(market, MAPPER, CLOCK);
      default -> new MaBandStrategy(market, MAPPER, CLOCK);
    };
    StrategyRequest request = switch (strategy.split(" ")[0]) {
      case "적립식" -> options(DcaStrategyRequest.builder(), condition).symbol("KO").startDate(START).endDate(END)
        .amountPerPurchase(WON).build();
      case "교차" -> options(MaCrossStrategyRequest.builder(), condition).symbol("KO").startDate(START).endDate(END)
        .investmentAmount(WON).executionTiming(timing(strategy)).build();
      default -> options(MaBandStrategyRequest.builder(), condition).symbol("KO").startDate(START).endDate(END)
        .investmentAmount(WON).bandWindow(40).executionTiming(timing(strategy)).build();
    };
    return Outcome.of(runner.execute(request));
  }

  private static Outcome portfolio(MarketDataPort market, String strategy, String condition) {
    PortfolioStrategy line = switch (strategy.split(" ")[0]) {
      case "단순" -> new PortfolioStrategy(PortfolioStrategyType.LUMP_SUM, null, null, null, null, null, null);
      case "적립식" -> new PortfolioStrategy(PortfolioStrategyType.DCA, null, null, null, null, null, null);
      case "교차" -> new PortfolioStrategy(PortfolioStrategyType.MA_CROSS, null, null, null, null, null, timing(strategy));
      default -> new PortfolioStrategy(PortfolioStrategyType.MA_BAND, null, null, 40, null, null, timing(strategy));
    };
    PortfolioRequest request = PortfolioRequest.builder().startDate(START).endDate(END)
      .assets(List.of(new PortfolioAsset("KO", WON, null, null, null, line, null)))
      .tradingFeeRate(FEE_RATE).slippageRate(SLIPPAGE_RATE).reinvestDividends(condition.contains("재투자"))
      .capitalGainsTax(condition.contains("양도세")).yearEndHarvest(condition.contains("연말 정리"))
      .periodEnd(periodEnd(condition)).purchaseFxRate(purchaseFx(condition)).build();
    return Outcome.of(PortfolioCalculator.of(request, new PortfolioEngine(market, CLOCK).run(request)));
  }

  // 현금 규칙이 다른 짝은 뺌: 적립식 줄은 받은 배당을 다음 회차에 먼저 쓰고, 신호 줄은 받은 배당으로 양도세를 냄
  static Stream<Arguments> pairs() {
    return Stream.of("단순", "적립식", "교차 종가", "교차 시가", "밴드 종가", "밴드 시가").flatMap(strategy -> Stream.of(
        "없음", "끝 매도", "양도세", "끝 매도 · 양도세", "끝 매도 · 양도세 · 연말 정리", "매수 환율", "배당", "배당 · 끝 매도",
        "배당 · 재투자", "배당 · 재투자 · 끝 매도 · 양도세")
      .filter(condition -> !condition.contains("배당") || strategy.equals("단순")
        || strategy.equals("적립식") == condition.contains("재투자"))
      .map(condition -> Arguments.of(strategy, condition)));
  }

  @ParameterizedTest(name = "{0} · 조건 {1}")
  @MethodSource("pairs")
  @DisplayName("넣은 돈 · 총 자산 · 양도세 · 일별 가치 · 지표가 같다")
  void sameAsSingleBacktest(String strategy, String condition) {
    MarketDataPort market = market(condition.contains("배당"));

    Outcome one = single(market, strategy, condition);
    Outcome portfolio = portfolio(market, strategy, condition);

    assertThat(portfolio.investedKrw()).isEqualByComparingTo(one.investedKrw());
    assertThat(portfolio.totalAssetKrw()).isCloseTo(one.totalAssetKrw(), KRW);
    assertThat(portfolio.returnPercent()).isCloseTo(one.returnPercent(), PERCENT);
    if (condition.contains("양도세")) {
      assertThat(portfolio.tax().totalTaxKrw()).isCloseTo(one.tax().totalTaxKrw(), KRW);
      assertThat(portfolio.tax().afterTaxValueKrw()).isCloseTo(one.tax().afterTaxValueKrw(), KRW);
    }
    assertThat(portfolio.days()).extracting(DailyValue::date)
      .containsExactlyElementsOf(one.days().stream().map(DailyValue::date).toList());
    for (int i = 0; i < one.days().size(); i++) {
      assertThat(portfolio.days().get(i).valueUsd()).as("%s", one.days().get(i).date())
        .isCloseTo(one.days().get(i).valueUsd(), USD);
      assertThat(portfolio.days().get(i).valueKrw()).as("%s", one.days().get(i).date())
        .isCloseTo(one.days().get(i).valueKrw(), KRW);
    }
    assertSameMetrics(portfolio.krw(), one.krw());
    assertSameMetrics(portfolio.usd(), one.usd());
  }

  private static void assertSameMetrics(PerformanceMetrics portfolio, PerformanceMetrics one) {
    assertThat(portfolio.cagr()).isCloseTo(one.cagr(), PERCENT);
    assertThat(portfolio.mdd()).isCloseTo(one.mdd(), PERCENT);
    assertThat(portfolio.volatility()).isCloseTo(one.volatility(), PERCENT);
    assertThat(portfolio.sharpe()).isCloseTo(one.sharpe(), PERCENT);
    assertThat(portfolio.monthlyReturns()).hasSameSizeAs(one.monthlyReturns());
  }
}
