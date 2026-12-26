package com.muscat.backtest.domain.engine;

import static com.muscat.backtest.Candles.candle;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import com.muscat.backtest.CandleMarket;
import com.muscat.backtest.common.enums.type.PeriodEnd;
import com.muscat.backtest.domain.dto.market.DividendDto;
import com.muscat.backtest.domain.dto.request.SimulationRequest;
import com.muscat.backtest.domain.dto.response.PurchaseDayReturn;
import com.muscat.backtest.domain.dto.response.SimulationResponse;
import com.muscat.backtest.domain.mapper.ResponseMapper;
import com.muscat.backtest.domain.service.impl.TradingSimulationServiceImpl;
import com.muscat.backtest.domain.service.support.BacktestHistoryRecorder;
import com.muscat.commonlib.dto.OHLCPriceDto;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

@DisplayName("PurchaseDayReturns 매수일별 수익률")
class PurchaseDayReturnsTest {

  private static final LocalDate FIRST = LocalDate.of(2021, 1, 4);
  private static final LocalDate END = LocalDate.of(2023, 6, 30);

  // 평일마다 0.2달러 · 날마다 0.3원씩 오르고 여섯 달마다 주당 1달러를 배당하는 시세
  private static final TradingSimulationServiceImpl SERVICE = new TradingSimulationServiceImpl(new CandleMarket(
    FIRST.datesUntil(END.plusDays(1))
      .filter(day -> day.getDayOfWeek() != DayOfWeek.SATURDAY && day.getDayOfWeek() != DayOfWeek.SUNDAY)
      .map(PurchaseDayReturnsTest::risingCandle).toList(),
    List.of(dividend(LocalDate.of(2021, 6, 15)), dividend(LocalDate.of(2021, 12, 20)), dividend(LocalDate.of(2022, 6, 15)),
      dividend(LocalDate.of(2022, 12, 20)), dividend(LocalDate.of(2023, 6, 15))),
    day -> new BigDecimal("1200").add(new BigDecimal("0.3").multiply(BigDecimal.valueOf(ChronoUnit.DAYS.between(FIRST, day))))),
    new ResponseMapper(), mock(BacktestHistoryRecorder.class),
    Clock.fixed(LocalDate.of(2025, 1, 6).atStartOfDay().toInstant(ZoneOffset.UTC), ZoneOffset.UTC));

  private static OHLCPriceDto risingCandle(LocalDate day) {
    return candle(day, new BigDecimal("100").add(new BigDecimal("0.2")
      .multiply(BigDecimal.valueOf(ChronoUnit.DAYS.between(FIRST, day)))).toPlainString());
  }

  private static DividendDto dividend(LocalDate exDate) {
    return new DividendDto("AAPL", exDate, exDate.plusDays(20), null, BigDecimal.ONE, "USD", "test");
  }

  private static SimulationResponse run(LocalDate boughtOn, boolean reinvest, boolean harvest, PeriodEnd periodEnd) {
    return SERVICE.runSimulation(SimulationRequest.builder().symbol("AAPL").purchaseDate(boughtOn).saleDate(END)
      .investmentAmount(new BigDecimal("50000000")).tradingFeeRate(new BigDecimal("0.0025"))
      .slippageRate(new BigDecimal("0.001")).reinvestDividends(reinvest).capitalGainsTax(true).yearEndHarvest(harvest)
      .periodEnd(periodEnd).build());
  }

  @ParameterizedTest(name = "재투자 {0} · 연말 정리 {1} · 기간 끝 {2}")
  @CsvSource({"false, false, HOLD", "true, false, HOLD", "false, true, HOLD", "true, true, HOLD",
    "false, false, SELL_AT_END", "true, false, SELL_AT_END", "false, true, SELL_AT_END", "true, true, SELL_AT_END"})
  @DisplayName("날마다 점은 그날 사는 단순 매수를 따로 돌린 총 수익률과 같다")
  void everyPointMatchesSeparateRun(boolean reinvest, boolean harvest, PeriodEnd periodEnd) {
    List<PurchaseDayReturn> points = run(FIRST, reinvest, harvest, periodEnd).getPurchaseDayReturns();

    for (LocalDate boughtOn : List.of(FIRST, LocalDate.of(2021, 12, 28), LocalDate.of(2022, 3, 2), LocalDate.of(2023, 6, 29))) {
      SimulationResponse separate = run(boughtOn, reinvest, harvest, periodEnd);
      assertThat(points).filteredOn(point -> point.date().equals(boughtOn)).singleElement()
        .extracting(PurchaseDayReturn::returnPercent).as("%s", boughtOn).isEqualTo(separate.getTotalReturnPercent());
    }
  }
}
