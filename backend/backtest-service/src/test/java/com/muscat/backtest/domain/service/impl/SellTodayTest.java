package com.muscat.backtest.domain.service.impl;

import static com.muscat.backtest.Candles.candle;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import com.muscat.backtest.CandleMarket;
import com.muscat.backtest.SymbolMarket;
import com.muscat.backtest.common.enums.type.PeriodEnd;
import com.muscat.backtest.domain.dto.market.DividendDto;
import com.muscat.backtest.domain.dto.request.DcaStrategyRequest;
import com.muscat.backtest.domain.dto.request.MaCrossStrategyRequest;
import com.muscat.backtest.domain.dto.request.PortfolioAsset;
import com.muscat.backtest.domain.dto.request.PortfolioRequest;
import com.muscat.backtest.domain.dto.request.SimulationRequest;
import com.muscat.backtest.domain.dto.response.PerformanceMetrics;
import com.muscat.backtest.domain.dto.response.ProfitBreakdown;
import com.muscat.backtest.domain.dto.response.SellToday;
import com.muscat.backtest.domain.dto.response.SimulationResponse;
import com.muscat.backtest.domain.dto.response.StrategyResponse;
import com.muscat.backtest.domain.dto.response.YearEndComparison;
import com.muscat.backtest.domain.engine.IndexRun;
import com.muscat.backtest.domain.engine.PortfolioEngine;
import com.muscat.backtest.domain.mapper.ResponseMapper;
import com.muscat.backtest.domain.port.MarketDataPort;
import com.muscat.backtest.domain.service.support.BacktestHistoryRecorder;
import com.muscat.backtest.domain.strategy.DCAStrategy;
import com.muscat.backtest.domain.strategy.MaCrossStrategy;
import com.muscat.commonlib.dto.OHLCPriceDto;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import org.assertj.core.data.Offset;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("평가일에 모두 팔면 손에 쥐는 돈 · 수익 분해 · 지수 결과")
class SellTodayTest {

  private static final LocalDate START = LocalDate.of(2021, 1, 4);
  private static final LocalDate END = LocalDate.of(2024, 1, 31);
  private static final Clock CLOCK = Clock.fixed(LocalDate.of(2025, 1, 6).atStartOfDay().toInstant(ZoneOffset.UTC),
    ZoneOffset.UTC);
  private static final BigDecimal FEE = new BigDecimal("0.0025");
  private static final BigDecimal SLIPPAGE = new BigDecimal("0.001");
  private static final BigDecimal DIVIDEND_TAX = new BigDecimal("0.15");
  private static final Function<LocalDate, BigDecimal> RISING_FX =
    day -> BigDecimal.valueOf(1100 + ChronoUnit.DAYS.between(START, day) / 5);
  private static final Function<LocalDate, BigDecimal> FLAT_FX = day -> new BigDecimal("1300");

  // 평일마다 100달러에서 dailyUp 씩 오르고 하루걸러 1달러씩 오르내리는 일봉
  private static List<OHLCPriceDto> candles(LocalDate from, String dailyUp) {
    List<OHLCPriceDto> candles = new ArrayList<>();
    BigDecimal close = new BigDecimal("100");
    boolean high = false;
    for (LocalDate day = from; !day.isAfter(END); day = day.plusDays(1)) {
      if (day.getDayOfWeek() != DayOfWeek.SATURDAY && day.getDayOfWeek() != DayOfWeek.SUNDAY) {
        candles.add(candle(day, close.add(high ? BigDecimal.ONE : BigDecimal.ZERO).toPlainString()));
        close = close.add(new BigDecimal(dailyUp));
        high = !high;
      }
    }
    return candles;
  }

  private static List<DividendDto> dividends() {
    return List.of(new DividendDto("ANY", LocalDate.of(2022, 3, 15), LocalDate.of(2022, 3, 30), null, new BigDecimal("2"), "USD", "TEST"),
      new DividendDto("ANY", LocalDate.of(2023, 3, 15), LocalDate.of(2023, 3, 30), null, new BigDecimal("3"), "USD", "TEST"));
  }

  private static MarketDataPort same(Function<LocalDate, BigDecimal> fx) {
    return new CandleMarket(candles(START, "0.1"), dividends(), fx);
  }

  // 지수만 다른 일봉인 시세
  private static MarketDataPort withIndex(List<OHLCPriceDto> index) {
    return new SymbolMarket(same(RISING_FX), IndexRun.SYMBOL, new CandleMarket(index, List.of(), RISING_FX));
  }

  private static SimulationResponse simple(MarketDataPort market, SimulationRequest request) {
    return new TradingSimulationServiceImpl(market, new ResponseMapper(), mock(BacktestHistoryRecorder.class), CLOCK)
      .runSimulation(request);
  }

  private static BacktestAnalysisServiceImpl analysis(MarketDataPort market) {
    ResponseMapper mapper = new ResponseMapper();
    return new BacktestAnalysisServiceImpl(
      new TradingSimulationServiceImpl(market, mapper, mock(BacktestHistoryRecorder.class), CLOCK),
      List.of(new DCAStrategy(market, mapper, CLOCK), new MaCrossStrategy(market, mapper, CLOCK)), market, mapper,
      mock(BacktestHistoryRecorder.class), new PortfolioEngine(market, CLOCK), CLOCK);
  }

  private static SimulationRequest.SimulationRequestBuilder<?, ?> simpleRequest() {
    return SimulationRequest.builder().symbol("AAPL").purchaseDate(START).saleDate(END)
      .investmentAmount(new BigDecimal("50000000")).tradingFeeRate(FEE).slippageRate(SLIPPAGE)
      .dividendTaxRate(DIVIDEND_TAX).capitalGainsTax(true);
  }

  private static DcaStrategyRequest.DcaStrategyRequestBuilder<?, ?> dcaRequest() {
    return DcaStrategyRequest.builder().symbol("AAPL").startDate(START).endDate(END)
      .amountPerPurchase(new BigDecimal("1000000")).tradingFeeRate(FEE).slippageRate(SLIPPAGE)
      .dividendTaxRate(DIVIDEND_TAX).capitalGainsTax(true);
  }

  private static BigDecimal profit(ProfitBreakdown parts) {
    return parts.priceKrw().add(parts.dividendKrw()).add(parts.fxKrw()).subtract(parts.costKrw()).subtract(parts.taxKrw());
  }

  private static void addsUp(SellToday sold) {
    assertThat(profit(sold.breakdown())).isEqualByComparingTo(sold.amountKrw().subtract(sold.investedKrw()));
  }

  @Test
  @DisplayName("종목과 지수의 시세가 같으면 적립식의 손에 쥐는 돈 · 세후 연평균이 지수와 같고 베타 1 · 추적 오차 0")
  void sameMarketSameResult() {
    for (boolean reinvest : List.of(false, true)) {
      for (boolean harvest : List.of(false, true)) {
        SellToday sold = analysis(same(RISING_FX))
          .runDcaStrategy(dcaRequest().reinvestDividends(reinvest).yearEndHarvest(harvest).build()).getSellToday();

        assertThat(sold.index().symbol()).isEqualTo("SPY");
        assertThat(sold.index().amountKrw()).isEqualByComparingTo(sold.amountKrw());
        assertThat(sold.index().returnPercent()).isEqualByComparingTo(sold.returnPercent());
        assertThat(sold.index().cagr()).isEqualByComparingTo(sold.cagr());
        assertThat(sold.index().relativeKrw().beta()).isEqualByComparingTo("1");
        assertThat(sold.index().relativeUsd().trackingError()).isEqualByComparingTo("0");
        addsUp(sold);
      }
    }
  }

  @Test
  @DisplayName("단순 매수도 지수와 같은 돈 · 비용 · 세금이라 시세가 같으면 센트 반올림 차이만 난다")
  void simpleAgainstSameIndex() {
    SellToday sold = simple(same(RISING_FX), simpleRequest().build()).getSellToday();

    assertThat(sold.index().amountKrw()).isCloseTo(sold.amountKrw(), Offset.offset(new BigDecimal("30")));
    assertThat(sold.index().cagr()).isEqualByComparingTo(sold.cagr());
    addsUp(sold);
  }

  @Test
  @DisplayName("끝까지 보유와 기간 끝 매도는 손에 쥐는 돈이 같고, 한 번 산 결과의 세후 연평균은 손에 쥐는 돈 ÷ 넣은 돈의 연환산")
  void holdEqualsSellAtEnd() {
    SimulationResponse held = simple(same(RISING_FX), simpleRequest().build());
    SimulationResponse sold = simple(same(RISING_FX), simpleRequest().periodEnd(PeriodEnd.SELL_AT_END).build());

    assertThat(held.getCapitalGainsTax().totalTaxKrw()).isEqualByComparingTo("0");
    assertThat(held.getSellToday()).isEqualTo(sold.getSellToday());
    assertThat(held.getSellToday().amountKrw()).isEqualByComparingTo(sold.getCapitalGainsTax().afterTaxValueKrw());
    assertThat(held.getSellToday().capitalGainsTax().totalTaxKrw()).isPositive();
    double years = ChronoUnit.DAYS.between(START, END) / 365.25;
    double cagr = Math.pow(held.getSellToday().amountKrw().doubleValue() / 50_000_000, 1 / years) - 1;
    assertThat(held.getSellToday().cagr().doubleValue()).isCloseTo(cagr * 100, Offset.offset(0.011));
  }

  @Test
  @DisplayName("환율이 그대로면 환율 몫은 반올림 차이뿐이고 주가 · 배당 · 비용은 손으로 센 값과 같다")
  void breakdownWithFlatFx() {
    SellToday sold = simple(same(FLAT_FX), simpleRequest().build()).getSellToday();
    ProfitBreakdown parts = sold.breakdown();

    // 넣은 38,461.54달러에서 수수료 96.15달러를 빼고 100.1달러에 383.27...주
    double shares = (50_000_000 / 1300.0 - 96.15) / 100.1;
    List<OHLCPriceDto> candles = candles(START, "0.1");
    double close = candles.getLast().closePrice().doubleValue();
    assertThat(parts.priceKrw().doubleValue()).isCloseTo(shares * (close - 100) * 1300, Offset.offset(100.0));
    assertThat(parts.dividendKrw().doubleValue()).isCloseTo(shares * 5 * 0.85 * 1300, Offset.offset(100.0));
    double sellFee = shares * close * 0.999 * 0.0025;
    double slippage = shares * 0.1 + shares * close * 0.001;
    assertThat(parts.costKrw().doubleValue()).isCloseTo((96.15 + sellFee + slippage) * 1300, Offset.offset(100.0));
    assertThat(parts.fxKrw().abs()).isLessThan(new BigDecimal("50"));
    addsUp(sold);
  }

  @Test
  @DisplayName("환율이 오르면 넣은 달러의 원화 값이 바뀐 만큼이 환율 몫")
  void fxShare() {
    SellToday sold = simple(same(RISING_FX), simpleRequest().build()).getSellToday();

    double endFx = RISING_FX.apply(END).doubleValue();
    assertThat(sold.breakdown().fxKrw().doubleValue())
      .isCloseTo(50_000_000 / 1100.0 * (endFx - 1100), Offset.offset(100.0));
  }

  @Test
  @DisplayName("양도세 계산을 끄면 세금 0 이고 지수도 세금 없이 견준다")
  void withoutTax() {
    SellToday sold = simple(same(RISING_FX), simpleRequest().capitalGainsTax(false).build()).getSellToday();

    assertThat(sold.capitalGainsTax()).isNull();
    assertThat(sold.breakdown().taxKrw()).isEqualByComparingTo("0");
    assertThat(sold.cagrUsd()).isCloseTo(sold.index().metricsUsd().cagr(), Offset.offset(new BigDecimal("0.01")));
    assertThat(sold.index().amountKrw()).isCloseTo(sold.amountKrw(), Offset.offset(new BigDecimal("30")));
  }

  @Test
  @DisplayName("이동평균 교차는 신호를 기다린 첫날부터 지수를 사고, 사고판 비용 · 세금까지 합이 맞는다")
  void crossBuysIndexFromFirstDay() {
    // 석 달 내린 뒤 오르는 시세
    List<OHLCPriceDto> candles = new ArrayList<>();
    candles(START, "-0.3").stream().filter(day -> day.date().isBefore(START.plusMonths(3))).forEach(candles::add);
    candles(START.plusMonths(3), "0.1").forEach(candles::add);
    MarketDataPort market = new CandleMarket(candles, List.of(), RISING_FX);
    StrategyResponse response = analysis(market).runMaCrossStrategy(MaCrossStrategyRequest.builder()
      .symbol("AAPL").startDate(START).endDate(END).investmentAmount(new BigDecimal("50000000")).shortWindow(2)
      .longWindow(5).tradingFeeRate(FEE).slippageRate(SLIPPAGE).dividendTaxRate(DIVIDEND_TAX).capitalGainsTax(true)
      .build());
    SellToday heldAll = simple(market, simpleRequest().build()).getSellToday();

    assertThat(response.getTransactions().getFirst().tradedOn()).isAfter(START.plusMonths(2));
    assertThat(response.getSellToday().index().amountKrw())
      .isCloseTo(heldAll.amountKrw(), Offset.offset(new BigDecimal("30")));
    addsUp(response.getSellToday());
  }

  @Test
  @DisplayName("포트폴리오도 시세가 같은 두 종목이면 지수와 같고 합이 맞는다")
  void portfolio() {
    for (boolean harvest : List.of(false, true)) {
      SellToday sold = analysis(same(RISING_FX)).runPortfolio(PortfolioRequest.builder().startDate(START).endDate(END)
        .assets(List.of(new PortfolioAsset("AAPL", new BigDecimal("30000000"), null, null, null, null, null),
          new PortfolioAsset("MSFT", new BigDecimal("20000000"), null, null, null, null, null)))
        .tradingFeeRate(FEE).slippageRate(SLIPPAGE).dividendTaxRate(DIVIDEND_TAX).capitalGainsTax(true)
        .yearEndHarvest(harvest).build()).sellToday();

      // 연말 정리는 원가를 종목마다 따로 세어 판 주식 수가 조금 다름
      assertThat(sold.index().amountKrw()).as("연말 정리 %s", harvest)
        .isCloseTo(sold.amountKrw(), Offset.offset(new BigDecimal(harvest ? "5000" : "300")));
      addsUp(sold);
    }
  }

  @Test
  @DisplayName("연말마다 공제를 채우면 세금은 줄고 매매 비용은 늘어 그 차이만큼 더 남는다")
  void yearEndCountsCosts() {
    for (boolean harvest : List.of(false, true)) {
      SellToday sold = analysis(same(RISING_FX)).runDcaStrategy(dcaRequest().yearEndHarvest(harvest).build()).getSellToday();
      YearEndComparison yearEnd = sold.yearEnd();

      assertThat(yearEnd.with().taxKrw()).isLessThan(yearEnd.without().taxKrw());
      assertThat(yearEnd.with().costKrw()).isGreaterThan(yearEnd.without().costKrw());
      assertThat(yearEnd.gainKrw()).isEqualByComparingTo(yearEnd.with().amountKrw().subtract(yearEnd.without().amountKrw()));
      assertThat(yearEnd.gainKrw()).isLessThan(yearEnd.without().taxKrw().subtract(yearEnd.with().taxKrw()));
      assertThat((harvest ? yearEnd.with() : yearEnd.without()).amountKrw()).isEqualByComparingTo(sold.amountKrw());
    }
  }

  @Test
  @DisplayName("지수보다 가파르게 오른 종목은 지수보다 많이 남고, 지수 지표를 같이 싣는다")
  void steeperThanIndex() {
    SellToday sold = simple(withIndex(candles(START, "0.02")), simpleRequest().build()).getSellToday();

    assertThat(sold.amountKrw()).isGreaterThan(sold.index().amountKrw());
    PerformanceMetrics index = sold.index().metricsKrw();
    assertThat(index.mdd()).isNegative();
    assertThat(index.sharpe()).isNotNull();
    assertThat(sold.index().relativeKrw().informationRatio()).isPositive();
  }

  @Test
  @DisplayName("지수 시세가 첫 매수일보다 늦게 시작하거나 없으면 지수 없이 낸다")
  void withoutIndex() {
    SellToday late = simple(withIndex(candles(START.plusMonths(2), "0.02")), simpleRequest().build()).getSellToday();
    SellToday none = simple(withIndex(List.of()), simpleRequest().build()).getSellToday();

    assertThat(late.index()).isNull();
    assertThat(none.index()).isNull();
    assertThat(late.amountKrw()).isPositive();
  }

  @Test
  @DisplayName("1년이 안 되면 연평균 · 지수와의 관계는 없고 기간 수익률만 있다")
  void shortPeriod() {
    SellToday sold = simple(same(RISING_FX), simpleRequest().saleDate(START.plusMonths(6)).build()).getSellToday();

    assertThat(sold.cagr()).isNull();
    assertThat(sold.index().cagr()).isNull();
    assertThat(sold.index().relativeKrw()).isNull();
    assertThat(sold.returnPercent()).isEqualByComparingTo(sold.index().returnPercent());
  }

  @Test
  @DisplayName("시작일이 휴장일인 1년도 연평균과 지수와의 관계를 같이 낸다")
  void yearFromHoliday() {
    SellToday sold = simple(same(RISING_FX), simpleRequest()
      .purchaseDate(LocalDate.of(2022, 1, 1)).saleDate(LocalDate.of(2022, 12, 31)).build()).getSellToday();

    assertThat(sold.index().cagr()).isNotNull();
    assertThat(sold.index().relativeKrw()).isNotNull();
    assertThat(sold.index().relativeUsd()).isNotNull();
  }
}
