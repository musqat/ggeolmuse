package com.muscat.backtest.domain.engine;

import static com.muscat.backtest.Candles.candle;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.mockito.Mockito.mock;

import com.muscat.backtest.common.enums.type.PeriodEnd;
import com.muscat.backtest.domain.calculation.PortfolioCalculator;
import com.muscat.backtest.domain.dto.market.DividendDto;
import com.muscat.backtest.domain.dto.market.FxRateDto;
import com.muscat.backtest.domain.dto.request.ConditionalStrategyRequest;
import com.muscat.backtest.domain.dto.request.DcaStrategyRequest;
import com.muscat.backtest.domain.dto.request.PortfolioAsset;
import com.muscat.backtest.domain.dto.request.PortfolioRequest;
import com.muscat.backtest.domain.dto.request.SimulationRequest;
import com.muscat.backtest.domain.dto.response.CapitalGainsTax;
import com.muscat.backtest.domain.dto.response.PortfolioResponse;
import com.muscat.backtest.domain.dto.response.SimulationResponse;
import com.muscat.backtest.domain.dto.response.StrategyResponse;
import com.muscat.backtest.domain.mapper.ResponseMapper;
import com.muscat.backtest.domain.port.MarketDataPort;
import com.muscat.backtest.domain.service.impl.TradingSimulationServiceImpl;
import com.muscat.backtest.domain.service.support.BacktestHistoryRecorder;
import com.muscat.backtest.domain.strategy.ConditionalPurchaseStrategy;
import com.muscat.backtest.domain.strategy.DCAStrategy;
import com.muscat.commonlib.dto.OHLCPriceDto;
import com.muscat.commonlib.dto.StockPriceDto;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.TreeMap;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("같은 날 같은 금액을 한 번 산 단순 매수 · 적립식 · 조건부 매수 · 포트폴리오 결과 비교")
class SameTradeAcrossPathsTest {

  private static final String SYMBOL = "AAPL";
  private static final LocalDate BUY = LocalDate.of(2024, 1, 3);
  private static final LocalDate LAST_CANDLE = LocalDate.of(2024, 6, 12);
  private static final LocalDate VALUATION = LocalDate.of(2024, 6, 16);
  private static final BigDecimal AMOUNT = new BigDecimal("13000000");
  private static final Clock CLOCK = Clock.fixed(LocalDate.of(2025, 1, 6).atStartOfDay().toInstant(ZoneOffset.UTC),
    ZoneOffset.UTC);

  // 총 자산 · 연도별 실현 이익 합 · 양도세(원 단위)
  private record Outcome(BigDecimal totalAssetKrw, BigDecimal gainKrw, BigDecimal taxKrw) {
    static Outcome of(BigDecimal totalAssetKrw, @Nullable CapitalGainsTax tax) {
      BigDecimal gain = tax == null ? BigDecimal.ZERO : tax.years().stream().map(CapitalGainsTax.Year::realizedGainKrw)
        .reduce(BigDecimal.ZERO, BigDecimal::add);
      return new Outcome(won(totalAssetKrw), won(gain), won(tax == null ? BigDecimal.ZERO : tax.totalTaxKrw()));
    }

    private static BigDecimal won(BigDecimal krw) {
      return krw.setScale(0, RoundingMode.HALF_UP);
    }
  }

  // 전날 110달러 · 산 날 100달러에서 평일마다 0.5달러씩 오르고 환율은 산 날 1300원에서 날마다 1원씩 오르는 시세
  private static final class RisingMarket implements MarketDataPort {
    private final NavigableMap<LocalDate, OHLCPriceDto> candles = new TreeMap<>();
    private final List<DividendDto> dividends;

    RisingMarket(List<DividendDto> dividends) {
      this.dividends = dividends;
      candles.put(BUY.minusDays(1), candle(BUY.minusDays(1), "110"));
      BigDecimal close = new BigDecimal("100");
      for (LocalDate day = BUY; !day.isAfter(LAST_CANDLE); day = day.plusDays(1)) {
        if (day.getDayOfWeek() != DayOfWeek.SATURDAY && day.getDayOfWeek() != DayOfWeek.SUNDAY) {
          candles.put(day, candle(day, close.toPlainString()));
          close = close.add(new BigDecimal("0.5"));
        }
      }
    }

    @Override
    public BigDecimal defaultFxRate() {
      return new BigDecimal("1350");
    }

    @Override
    public @Nullable OHLCPriceDto getOHLCPrice(String symbol, String date) {
      return candles.get(LocalDate.parse(date));
    }

    @Override
    public List<OHLCPriceDto> getOHLCPriceRange(String symbol, String startDate, String endDate) {
      return List.copyOf(candles.subMap(LocalDate.parse(startDate), true, LocalDate.parse(endDate), true).values());
    }

    @Override
    public @Nullable StockPriceDto getCurrentPrice(String symbol) {
      return null;
    }

    @Override
    public List<DividendDto> getDividendHistory(String symbol, String startDate, String endDate) {
      return dividends.stream().filter(paid -> !paid.exDate().isBefore(LocalDate.parse(startDate))
        && !paid.exDate().isAfter(LocalDate.parse(endDate))).toList();
    }

    @Override
    public FxRateDto getFxRate(String date) {
      LocalDate day = LocalDate.parse(date);
      return new FxRateDto(day, BigDecimal.valueOf(1300 + ChronoUnit.DAYS.between(BUY, day)));
    }

    @Override
    public Map<String, BigDecimal> getBulkFxRates(List<String> dates) {
      return dates.stream().distinct().collect(Collectors.toMap(date -> date, date -> getFxRate(date).rate()));
    }

    @Override
    public @Nullable FxRateDto getLatestFxRate() {
      return null;
    }
  }

  // 경로 이름마다 결과
  private static Map<String, Outcome> outcomes(List<DividendDto> dividends, PeriodEnd periodEnd, boolean reinvest,
                                               @Nullable String purchaseFx, @Nullable String currentFx) {
    MarketDataPort market = new RisingMarket(dividends);
    ResponseMapper mapper = new ResponseMapper();
    BigDecimal feeRate = new BigDecimal("0.001");
    SimulationResponse simple = new TradingSimulationServiceImpl(market, mapper, mock(BacktestHistoryRecorder.class), CLOCK)
      .runSimulation(SimulationRequest.builder().symbol(SYMBOL).purchaseDate(BUY).saleDate(VALUATION)
        .investmentAmount(AMOUNT).tradingFeeRate(feeRate).dividendTaxRate(BigDecimal.ZERO).capitalGainsTax(true)
        .periodEnd(periodEnd).reinvestDividends(reinvest)
        .purchaseFxRate(number(purchaseFx)).currentFxRate(number(currentFx)).build(), false);
    StrategyResponse dca = new DCAStrategy(market, mapper, CLOCK).execute(DcaStrategyRequest.builder().symbol(SYMBOL)
      .startDate(BUY).endDate(VALUATION).amountPerPurchase(AMOUNT).totalInvestmentLimit(AMOUNT)
      .tradingFeeRate(feeRate).dividendTaxRate(BigDecimal.ZERO).capitalGainsTax(true)
      .periodEnd(periodEnd).reinvestDividends(reinvest)
      .purchaseFxRate(number(purchaseFx)).currentFxRate(number(currentFx)).build());
    StrategyResponse conditional = new ConditionalPurchaseStrategy(market, mapper, CLOCK).execute(
      ConditionalStrategyRequest.builder().symbol(SYMBOL).startDate(BUY.minusDays(1)).endDate(VALUATION).amountPerPurchase(AMOUNT)
        .maxPurchases(1).dropPercentage(new BigDecimal("0.05"))
        .tradingFeeRate(feeRate).dividendTaxRate(BigDecimal.ZERO).capitalGainsTax(true)
        .periodEnd(periodEnd).reinvestDividends(reinvest)
        .purchaseFxRate(number(purchaseFx)).currentFxRate(number(currentFx)).build());
    PortfolioRequest portfolioRequest = PortfolioRequest.builder().startDate(BUY).endDate(VALUATION)
      .assets(List.of(new PortfolioAsset(SYMBOL, AMOUNT, null, null, null, null, null)))
      .tradingFeeRate(feeRate).dividendTaxRate(BigDecimal.ZERO).capitalGainsTax(true)
      .periodEnd(periodEnd).reinvestDividends(reinvest)
      .purchaseFxRate(number(purchaseFx)).currentFxRate(number(currentFx)).build();
    PortfolioResponse portfolio = PortfolioCalculator.of(portfolioRequest,
      new PortfolioEngine(market, CLOCK).run(portfolioRequest));
    Map<String, Outcome> outcomes = new TreeMap<>();
    outcomes.put("단순", Outcome.of(simple.getTotalAssetKrw(), simple.getCapitalGainsTax()));
    outcomes.put("적립식", Outcome.of(dca.getTotalAssetKrw(), dca.getCapitalGainsTax()));
    outcomes.put("조건부", Outcome.of(conditional.getTotalAssetKrw(), conditional.getCapitalGainsTax()));
    outcomes.put("포트폴리오", Outcome.of(portfolio.totalAssetKrw(), portfolio.capitalGainsTax()));
    return outcomes;
  }

  private static @Nullable BigDecimal number(@Nullable String value) {
    return value == null ? null : new BigDecimal(value);
  }

  private static void assertAll(Map<String, Outcome> outcomes, String totalAssetKrw, String gainKrw, String taxKrw) {
    assertThat(outcomes).hasSize(4).values().as(outcomes.toString()).containsOnly(
      new Outcome(new BigDecimal(totalAssetKrw), new BigDecimal(gainKrw), new BigDecimal(taxKrw)));
  }

  // 1주당 1달러 · 배당락일 2024-02-09 와 2024-05-10, 지급일은 토요일 2024-02-17 과 2024-05-16
  private static List<DividendDto> paidTwice() {
    return List.of(dividend(LocalDate.of(2024, 2, 9), LocalDate.of(2024, 2, 17)),
      dividend(LocalDate.of(2024, 5, 10), LocalDate.of(2024, 5, 16)));
  }

  private static DividendDto dividend(LocalDate exDate, LocalDate payDate) {
    return new DividendDto(SYMBOL, exDate, payDate, null, BigDecimal.ONE, "USD", "test");
  }

  @Test
  @DisplayName("끝까지 보유하면 현금 배당까지 더한 총 자산이 같음")
  void held() {
    assertAll(outcomes(paidTwice(), PeriodEnd.HOLD, false, null, null), "23343383", "0", "0");
  }

  @Test
  @DisplayName("기간 끝에 팔면 실현 이익을 판 날의 결제일 환율로 셈")
  void soldAtEnd() {
    assertAll(outcomes(List.of(), PeriodEnd.SELL_AT_END, false, null, null), "23027632", "9980476", "1645704");
  }

  @Test
  @DisplayName("수동 환율이 있으면 기간 끝 매도의 실현 이익을 평가일 환율로 셈")
  void soldAtEndWithManualFx() {
    assertAll(outcomes(List.of(), PeriodEnd.SELL_AT_END, false, "1300", "1400"), "22005928", "9005928", "1431304");
    assertAll(outcomes(List.of(), PeriodEnd.SELL_AT_END, false, "1300", null), "23027632", "10027632", "1656079");
    assertAll(outcomes(List.of(), PeriodEnd.SELL_AT_END, false, null, "1400"), "22005928", "9005928", "1431304");
  }

  @Test
  @DisplayName("배당을 재투자하면 네 경로가 지급일이나 그 뒤 첫 거래일에 더 사 총 자산이 같음")
  void reinvested() {
    // 적립식 · 조건부는 주식 평가액을 달러 두 자리로 반올림해 몇 원 차이
    assertThat(outcomes(paidTwice(), PeriodEnd.HOLD, true, null, null)).hasSize(4).values()
      .allSatisfy(outcome -> assertThat(outcome.totalAssetKrw()).isCloseTo(new BigDecimal("23405625"),
        within(BigDecimal.TEN)));
  }

  @Test
  @DisplayName("배당을 재투자하고 기간 끝에 팔면 실현 이익 · 양도세까지 같음")
  void reinvestedThenSold() {
    assertAll(outcomes(paidTwice(), PeriodEnd.SELL_AT_END, true, null, null), "23382214", "10055277", "1662160");
  }
}
