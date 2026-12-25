package com.muscat.backtest.domain.engine;

import static com.muscat.backtest.Candles.candle;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import com.muscat.backtest.domain.calculation.PortfolioCalculator;
import com.muscat.backtest.domain.dto.market.DividendDto;
import com.muscat.backtest.domain.dto.market.FxRateDto;
import com.muscat.backtest.domain.dto.request.ConditionalStrategyRequest;
import com.muscat.backtest.domain.dto.request.DcaStrategyRequest;
import com.muscat.backtest.domain.dto.request.PortfolioAsset;
import com.muscat.backtest.domain.dto.request.PortfolioRequest;
import com.muscat.backtest.domain.dto.request.SimulationRequest;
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

  // 경로 이름마다 총 자산(원)
  private static Map<String, BigDecimal> totalAssets(List<DividendDto> dividends) {
    MarketDataPort market = new RisingMarket(dividends);
    ResponseMapper mapper = new ResponseMapper();
    BigDecimal feeRate = new BigDecimal("0.001");
    SimulationResponse simple = new TradingSimulationServiceImpl(market, mapper, mock(BacktestHistoryRecorder.class), CLOCK)
      .runSimulation(SimulationRequest.builder().symbol(SYMBOL).purchaseDate(BUY).saleDate(VALUATION)
        .investmentAmount(AMOUNT).tradingFeeRate(feeRate).dividendTaxRate(BigDecimal.ZERO).build(), false);
    StrategyResponse dca = new DCAStrategy(market, mapper, CLOCK).execute(DcaStrategyRequest.builder().symbol(SYMBOL)
      .startDate(BUY).endDate(VALUATION).amountPerPurchase(AMOUNT).totalInvestmentLimit(AMOUNT)
      .tradingFeeRate(feeRate).dividendTaxRate(BigDecimal.ZERO).build());
    StrategyResponse conditional = new ConditionalPurchaseStrategy(market, mapper, CLOCK).execute(
      ConditionalStrategyRequest.builder().symbol(SYMBOL).startDate(BUY.minusDays(1)).endDate(VALUATION).amountPerPurchase(AMOUNT)
        .maxPurchases(1).dropPercentage(new BigDecimal("0.05"))
        .tradingFeeRate(feeRate).dividendTaxRate(BigDecimal.ZERO).build());
    PortfolioRequest portfolioRequest = PortfolioRequest.builder().startDate(BUY).endDate(VALUATION)
      .assets(List.of(new PortfolioAsset(SYMBOL, AMOUNT, null, null, null, null, null)))
      .tradingFeeRate(feeRate).dividendTaxRate(BigDecimal.ZERO).build();
    PortfolioResponse portfolio = PortfolioCalculator.of(portfolioRequest,
      new PortfolioEngine(market, CLOCK).run(portfolioRequest));
    Map<String, BigDecimal> totals = new TreeMap<>();
    totals.put("단순", simple.getTotalAssetKrw());
    totals.put("적립식", dca.getTotalAssetKrw());
    totals.put("조건부", conditional.getTotalAssetKrw());
    totals.put("포트폴리오", portfolio.totalAssetKrw());
    return totals;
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
    Map<String, BigDecimal> totals = totalAssets(paidTwice());

    assertThat(totals).hasSize(4);
    assertThat(totals.values()).as(totals.toString())
      .allSatisfy(total -> assertThat(total).isEqualByComparingTo("23343383"));
  }
}
