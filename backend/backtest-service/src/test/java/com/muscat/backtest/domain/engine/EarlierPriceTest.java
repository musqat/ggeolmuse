package com.muscat.backtest.domain.engine;

import static com.muscat.backtest.Candles.candle;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import com.muscat.backtest.CandleMarket;
import com.muscat.backtest.domain.calculation.PortfolioCalculator;
import com.muscat.backtest.domain.dto.request.DcaStrategyRequest;
import com.muscat.backtest.domain.dto.request.PortfolioAsset;
import com.muscat.backtest.domain.dto.request.PortfolioRequest;
import com.muscat.backtest.domain.dto.request.SimulationRequest;
import com.muscat.backtest.domain.dto.response.EarlierPrice;
import com.muscat.backtest.domain.mapper.ResponseMapper;
import com.muscat.backtest.domain.port.MarketDataPort;
import com.muscat.backtest.domain.service.impl.TradingSimulationServiceImpl;
import com.muscat.backtest.domain.service.support.BacktestHistoryRecorder;
import com.muscat.backtest.domain.strategy.DCAStrategy;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("종료일에 일봉이 없어 그 전 종가로 계산한 종목")
class EarlierPriceTest {

  private static final String SYMBOL = "AAPL";
  private static final LocalDate BUY = LocalDate.of(2024, 6, 3);
  private static final LocalDate LAST_CANDLE = LocalDate.of(2024, 6, 12);
  private static final LocalDate END = LocalDate.of(2024, 6, 16);
  private static final BigDecimal AMOUNT = new BigDecimal("1000000");
  private static final MarketDataPort MARKET = new CandleMarket(
    List.of(candle(BUY, "100"), candle(LocalDate.of(2024, 6, 10), "105"), candle(LAST_CANDLE, "110")), List.of(),
    day -> new BigDecimal("1300"));

  @Test
  @DisplayName("단순 매수 · 적립식 · 포트폴리오 모두 종목과 마지막 일봉 날짜를 싣는다")
  void earlierThanEnd() {
    EarlierPrice expected = new EarlierPrice(SYMBOL, LAST_CANDLE);

    assertThat(simple(END)).containsExactly(expected);
    assertThat(dca(END)).containsExactly(expected);
    assertThat(portfolio(END, END.plusYears(1))).containsExactly(expected);
  }

  @Test
  @DisplayName("종료일에 일봉이 있으면 빈 목록")
  void candleOnEnd() {
    assertThat(simple(LAST_CANDLE)).isEmpty();
    assertThat(dca(LAST_CANDLE)).isEmpty();
    assertThat(portfolio(LAST_CANDLE, END.plusYears(1))).isEmpty();
  }

  @Test
  @DisplayName("오늘 평가하면 오늘 일봉이 아직 없어도 빈 목록")
  void valuedToday() {
    assertThat(portfolio(END, END)).isEmpty();
  }

  private static List<EarlierPrice> simple(LocalDate end) {
    return new TradingSimulationServiceImpl(MARKET, new ResponseMapper(), mock(BacktestHistoryRecorder.class),
      clock(END.plusYears(1))).runSimulation(SimulationRequest.builder().symbol(SYMBOL).purchaseDate(BUY).saleDate(end)
        .investmentAmount(AMOUNT).dividendTaxRate(BigDecimal.ZERO).build(), false).getEarlierPrices();
  }

  private static List<EarlierPrice> dca(LocalDate end) {
    return new DCAStrategy(MARKET, new ResponseMapper(), clock(END.plusYears(1))).execute(DcaStrategyRequest.builder()
      .symbol(SYMBOL).startDate(BUY).endDate(end).amountPerPurchase(AMOUNT).totalInvestmentLimit(AMOUNT)
      .dividendTaxRate(BigDecimal.ZERO).build()).getEarlierPrices();
  }

  private static List<EarlierPrice> portfolio(LocalDate end, LocalDate today) {
    PortfolioRequest request = PortfolioRequest.builder().startDate(BUY).endDate(end)
      .assets(List.of(new PortfolioAsset(SYMBOL, AMOUNT, null, null, null, null, null)))
      .dividendTaxRate(BigDecimal.ZERO).currentFxRate(new BigDecimal("1300")).build();
    return PortfolioCalculator.of(request, new PortfolioEngine(MARKET, clock(today)).run(request)).earlierPrices();
  }

  private static Clock clock(LocalDate today) {
    return Clock.fixed(today.atStartOfDay().toInstant(ZoneOffset.UTC), ZoneOffset.UTC);
  }
}
