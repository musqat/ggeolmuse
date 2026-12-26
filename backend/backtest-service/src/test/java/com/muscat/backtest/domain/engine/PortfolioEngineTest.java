package com.muscat.backtest.domain.engine;

import static com.muscat.backtest.Candles.bar;
import static com.muscat.backtest.Candles.candle;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.lenient;

import com.muscat.backtest.common.enums.response.BacktestResponse;
import com.muscat.backtest.common.enums.type.DcaFrequency;
import com.muscat.backtest.common.enums.type.ExecutionTiming;
import com.muscat.backtest.common.enums.type.PeriodEnd;
import com.muscat.backtest.common.enums.type.PortfolioAllocation;
import com.muscat.backtest.common.enums.type.PortfolioMethod;
import com.muscat.backtest.common.enums.type.PortfolioRebalance;
import com.muscat.backtest.common.enums.type.PortfolioStrategyType;
import com.muscat.backtest.common.enums.type.PortfolioTaxSale;
import com.muscat.backtest.common.enums.type.TradeReason;
import com.muscat.backtest.common.exception.BacktestException;
import com.muscat.backtest.domain.calculation.CapitalGainsTaxCalculator;
import com.muscat.backtest.domain.calculation.PortfolioCalculator;
import com.muscat.backtest.domain.dto.market.DividendDto;
import com.muscat.backtest.domain.dto.market.FxRateDto;
import com.muscat.backtest.domain.dto.request.PortfolioAsset;
import com.muscat.backtest.domain.dto.request.PortfolioRequest;
import com.muscat.backtest.domain.dto.request.PortfolioStrategy;
import com.muscat.backtest.domain.dto.response.CapitalGainsTax;
import com.muscat.backtest.domain.dto.response.DailyValue;
import com.muscat.backtest.domain.model.StrategyTransaction;
import com.muscat.backtest.domain.port.MarketDataPort;
import com.muscat.commonlib.dto.OHLCPriceDto;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.assertj.core.groups.Tuple;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
@DisplayName("PortfolioEngine 여러 종목을 현금 하나로 사고 평가")
class PortfolioEngineTest {

  private static final LocalDate START = LocalDate.of(2024, 3, 4);
  private static final LocalDate APR = LocalDate.of(2024, 4, 4);
  private static final LocalDate MAY = LocalDate.of(2024, 5, 6);
  private static final BigDecimal FX = new BigDecimal("1300");

  @Mock
  private MarketDataPort marketData;

  private PortfolioEngine engine;

  @BeforeEach
  void setUp() {
    engine = new PortfolioEngine(marketData, Clock.systemDefaultZone());
    lenient().when(marketData.defaultFxRate()).thenReturn(new BigDecimal("1350"));
    lenient().when(marketData.getDividendHistory(anyString(), anyString(), anyString())).thenReturn(List.of());
  }

  private static LocalDate day(int offset) {
    return START.plusDays(offset);
  }

  private void prices(String symbol, OHLCPriceDto... candles) {
    given(marketData.getOHLCPriceRange(eq(symbol), anyString(), anyString())).willReturn(List.of(candles));
  }

  // 종목 하나의 배당(배당락일 · 주당 USD)
  private void dividends(String symbol, DividendDto... dividends) {
    given(marketData.getDividendHistory(eq(symbol), anyString(), anyString())).willReturn(List.of(dividends));
  }

  private static DividendDto dividend(String symbol, LocalDate exDate, String amount) {
    return new DividendDto(symbol, exDate, exDate, null, amount == null ? null : new BigDecimal(amount), "USD", "test");
  }

  private static PortfolioAsset asset(String symbol, String amount) {
    return selling(symbol, amount, null, null);
  }

  // 익절 · 손절 비율이 있는 금액 줄
  private static PortfolioAsset selling(String symbol, String amount, String takeProfitRate, String stopLossRate) {
    return new PortfolioAsset(symbol, new BigDecimal(amount), null,
      takeProfitRate == null ? null : new BigDecimal(takeProfitRate),
      stopLossRate == null ? null : new BigDecimal(stopLossRate), null, null);
  }

  // 줄 전략이 있는 금액 줄
  private static PortfolioAsset planned(String symbol, String amount, PortfolioStrategyType type) {
    return planned(symbol, amount, null, new PortfolioStrategy(type, null, null, null, null, null, null));
  }

  // 줄 전략 · 익절 비율이 있는 금액 줄
  private static PortfolioAsset planned(String symbol, String amount, String takeProfitRate,
                                        PortfolioStrategy strategy) {
    return new PortfolioAsset(symbol, new BigDecimal(amount), null,
      takeProfitRate == null ? null : new BigDecimal(takeProfitRate), null, strategy, null);
  }

  // 이동평균 교차(짧은 · 긴 기간)
  private static PortfolioStrategy cross(int shortWindow, int longWindow) {
    return new PortfolioStrategy(PortfolioStrategyType.MA_CROSS, shortWindow, longWindow, null, null, null,
      ExecutionTiming.SAME_DAY_CLOSE);
  }

  // 이동평균 밴드(평균 기간 · 위 · 아래 비율)
  private static PortfolioStrategy band(int window, String upperRate, String lowerRate) {
    return new PortfolioStrategy(PortfolioStrategyType.MA_BAND, null, null, window, new BigDecimal(upperRate),
      new BigDecimal(lowerRate), ExecutionTiming.SAME_DAY_CLOSE);
  }

  // 시작일 전 3거래일 · 3월 4일 10 달러, 3월 5일 골든 크로스(12.5) · 3월 7일 데드 크로스(7.5)인 짧은 2 · 긴 3 거래일 일봉 앞부분
  private static List<OHLCPriceDto> crossing(String symbol) {
    return List.of(candle(symbol, day(-3), "10"), candle(symbol, day(-2), "10"), candle(symbol, day(-1), "10"),
      candle(symbol, day(0), "10"), candle(symbol, day(1), "12.5"), candle(symbol, day(2), "12.5"),
      candle(symbol, day(3), "7.5"));
  }

  private void prices(String symbol, List<OHLCPriceDto> head, OHLCPriceDto... tail) {
    given(marketData.getOHLCPriceRange(eq(symbol), anyString(), anyString()))
      .willReturn(Stream.concat(head.stream(), Stream.of(tail)).toList());
  }

  // 시작일 ~ 종료일 · 매수 · 현재 환율 1300 고정 · 수수료 없음
  private static PortfolioRequest.PortfolioRequestBuilder request(LocalDate end, PortfolioAsset... assets) {
    return PortfolioRequest.builder().dividendTaxRate(BigDecimal.ZERO).startDate(START).endDate(end).assets(List.of(assets))
      .purchaseFxRate(FX).currentFxRate(FX);
  }

  // 적립식 매달(투자일 4일) 시세: 3월 4일 · 4월 4일 · 5월 6일(5월 4일 토요일 다음 거래일)
  private void monthly(String symbol, String march, String april, String may) {
    prices(symbol, candle(symbol, START, march), candle(symbol, APR, april), candle(symbol, MAY, may));
  }

  private static String plain(BigDecimal value) {
    return value == null ? null : value.stripTrailingZeros().toPlainString();
  }

  // 종목 · 이유 · 거래일 · 이유 글 · 가격 · 주식 수 · 넣은 원화
  private static List<Tuple> trades(PortfolioEngine.Result result) {
    return result.transactions().stream()
      .map(tx -> tuple(tx.getSymbol(), tx.getReason(), tx.tradedOn(), tx.getTrigger(), plain(tx.getPrice()),
        plain(tx.getShares()), plain(tx.getAmount())))
      .toList();
  }

  private static List<Tuple> daily(PortfolioEngine.Result result) {
    return result.performance().dailyValues().stream()
      .map(value -> tuple(value.date(), plain(value.valueUsd()), plain(value.valueKrw())))
      .toList();
  }

  private static List<Tuple> positions(PortfolioEngine.Result result) {
    return result.positions().stream()
      .map(position -> tuple(position.symbol(), plain(position.plannedKrw()), plain(position.shares()),
        plain(position.closeUsd()), plain(position.valueKrw())))
      .toList();
  }

  @Nested
  @DisplayName("한 번에 사기")
  class LumpSum {

    @Test
    @DisplayName("줄마다 기간 안 줄의 종목 첫 거래일에 금액 전부로 사고 날마다 일봉이 없는 종목은 앞 가장 늦은 종가로 합쳐 평가한다")
    void buysEachOnItsFirstTradingDay() {
      // AAA 는 이틀째 일봉 없음, BBB 는 이틀째 상장
      prices("AAA", candle("AAA", day(0), "10"), candle("AAA", day(2), "12"));
      prices("BBB", candle("BBB", day(1), "20"), candle("BBB", day(2), "25"));

      PortfolioEngine.Result result = engine.run(
        request(day(2), asset("aaa ", "1300000"), asset("BBB", "2600000")).build());

      assertThat(trades(result)).containsExactly(
        tuple("AAA", TradeReason.BUY, day(0), "한 번에 매수", "10", "100", "1300000"),
        tuple("BBB", TradeReason.BUY, day(1), "한 번에 매수", "20", "100", "2600000"));
      assertThat(daily(result)).containsExactly(
        tuple(day(0), "1000", "1300000"), tuple(day(1), "3000", "3900000"), tuple(day(2), "3700", "4810000"));
      assertThat(positions(result)).containsExactly(
        tuple("AAA", "1300000", "100", "12", "1560000"), tuple("BBB", "2600000", "100", "25", "3250000"));
      assertThat(result.startDate()).isEqualTo(day(0));
      assertThat(result.valuationDate()).isEqualTo(day(2));
      assertThat(plain(result.totalInvestedKrw())).isEqualTo("3900000");
      assertThat(plain(result.stockValueKrw())).isEqualTo("4810000");
      assertThat(plain(result.cashUsd())).isEqualTo("0");
      assertThat(plain(result.totalAssetKrw())).isEqualTo("4810000");
      assertThat(result.performance().metricsUsd()).isNotNull();
    }

    @Test
    @DisplayName("비율 방식은 총액 × 비율 ÷ 100 을 원 단위로 반올림한 금액으로 산다")
    void weightAllocation() {
      prices("AAA", candle("AAA", day(0), "10"));
      prices("BBB", candle("BBB", day(0), "10"));

      PortfolioEngine.Result result = engine.run(request(day(0),
        new PortfolioAsset("AAA", null, new BigDecimal("33.33"), null, null, null, null),
        new PortfolioAsset("BBB", null, new BigDecimal("66.67"), null, null, null, null))
        .allocation(PortfolioAllocation.WEIGHT).totalAmount(new BigDecimal("1000001")).build());

      assertThat(result.transactions()).extracting(tx -> plain(tx.getAmount())).containsExactly("333300", "666701");
      assertThat(result.positions()).extracting(position -> plain(position.plannedKrw()))
        .containsExactly("333300", "666701");
      assertThat(plain(result.totalInvestedKrw())).isEqualTo("1000001");
    }

    @Test
    @DisplayName("배당 이력을 못 받은 줄은 배당 없이 계산하고 줄의 종목을 요청 순서로 배당 못 받은 종목에 남김")
    void dividendsUnavailable() {
      prices("AAA", candle("AAA", day(0), "10"));
      prices("BBB", candle("BBB", day(0), "20"));
      prices("CCC", candle("CCC", day(0), "30"));
      given(marketData.getDividendHistory(eq("CCC"), anyString(), anyString())).willReturn(null);
      given(marketData.getDividendHistory(eq("AAA"), anyString(), anyString())).willReturn(null);

      PortfolioEngine.Result result = engine.run(request(day(0), asset("CCC", "1300000"), asset("AAA", "1300000"),
        asset("BBB", "1300000")).build());

      assertThat(result.dividendUnavailableSymbols()).containsExactly("CCC", "AAA");
      assertThat(result.dividends()).isEmpty();
    }

    @Test
    @DisplayName("줄 하나라도 기간 안 쓸 수 있는 일봉이 없으면 DATA_NOT_FOUND")
    void noPricesForOneLine() {
      prices("AAA", candle("AAA", day(0), "10"));
      prices("BBB", candle("BBB", day(0), "0"));

      assertThatThrownBy(() -> engine.run(request(day(0), asset("AAA", "1300000"), asset("BBB", "1300000")).build()))
        .isInstanceOf(BacktestException.class)
        .extracting("code")
        .isEqualTo(BacktestResponse.DATA_NOT_FOUND);
    }
  }

  @Nested
  @DisplayName("적립식")
  class Dca {

    @Test
    @DisplayName("줄마다 회차일에 회당 금액으로 사고 넣은 돈은 새로 넣은 원화 합이다")
    void buysEachRound() {
      monthly("AAA", "10", "20", "25");
      monthly("BBB", "50", "40", "100");

      PortfolioEngine.Result result = engine.run(request(MAY, asset("AAA", "130000"), asset("BBB", "260000"))
        .method(PortfolioMethod.DCA).build());

      assertThat(trades(result)).containsExactly(
        tuple("AAA", TradeReason.DCA_BUY, START, "월정액", "10", "10", "130000"),
        tuple("BBB", TradeReason.DCA_BUY, START, "월정액", "50", "4", "260000"),
        tuple("AAA", TradeReason.DCA_BUY, APR, "월정액", "20", "5", "130000"),
        tuple("BBB", TradeReason.DCA_BUY, APR, "월정액", "40", "5", "260000"),
        tuple("AAA", TradeReason.DCA_BUY, MAY, "월정액", "25", "4", "130000"),
        tuple("BBB", TradeReason.DCA_BUY, MAY, "월정액", "100", "2", "260000"));
      // 5월 4일 계획 회차를 5월 6일에 삼
      assertThat(result.transactions().get(4).getDate()).isEqualTo(LocalDate.of(2024, 5, 4));
      assertThat(plain(result.totalInvestedKrw())).isEqualTo("1170000");
      // AAA 19주 × 25 + BBB 11주 × 100 = 1575달러
      assertThat(plain(result.totalAssetKrw())).isEqualTo("2047500");
    }

    @Test
    @DisplayName("주기 · 투자일 · 투자 주기를 주면 그대로 회차를 짜고 종료일이 오늘 뒤면 오늘 평가한다")
    void scheduleOptions() {
      LocalDate march5 = LocalDate.of(2024, 3, 5);
      prices("AAA", candle("AAA", START, "10"), candle("AAA", march5, "10"), candle("AAA", LocalDate.of(2024, 4, 5), "10"),
        candle("AAA", MAY, "10"));

      PortfolioEngine.Result result = engine.run(request(LocalDate.of(2099, 12, 31), asset("AAA", "13000"))
        .method(PortfolioMethod.DCA).frequency(DcaFrequency.MONTHLY).firstPurchaseDate(START).purchaseDay(5)
        .investmentInterval(2).build());

      // 3월 5일 · 5월 5일(일요일 다음 거래일 5월 6일)
      assertThat(result.transactions()).extracting(tx -> tuple(tx.getDate(), tx.tradedOn()))
        .containsExactly(tuple(march5, march5), tuple(LocalDate.of(2024, 5, 5), MAY));
      assertThat(result.valuationDate()).isEqualTo(LocalDate.now());
    }

    @Test
    @DisplayName("현금 배당은 공용 현금으로 두고 다음 회차 매수가 먼저 쓰고 모자란 만큼만 새 돈을 넣는다")
    void cashDividendFundsNextRound() {
      monthly("AAA", "10", "20", "25");
      monthly("BBB", "50", "40", "100");
      // 4월 1일 배당락 주당 1달러 × 10주, 원천징수 15% 뒤 8.50달러
      dividends("AAA", dividend("AAA", LocalDate.of(2024, 4, 1), "1"));

      PortfolioEngine.Result result = engine.run(request(MAY, asset("AAA", "130000"), asset("BBB", "260000"))
        .method(PortfolioMethod.DCA).dividendTaxRate(new BigDecimal("0.15")).build());

      assertThat(result.dividends()).extracting(d -> tuple(d.symbol(), d.exDate(), plain(d.amountUsd()), plain(d.fxRate())))
        .containsExactly(tuple("AAA", LocalDate.of(2024, 4, 1), "8.5", "1300"));
      StrategyTransaction april = result.transactions().get(2);
      // 8.50달러 + 118,950원(91.50달러)으로 100달러어치
      assertThat(tuple(plain(april.getCashUsed()), plain(april.getAmount()), plain(april.getShares())))
        .isEqualTo(tuple("8.5", "118950", "5"));
      assertThat(plain(result.totalInvestedKrw())).isEqualTo("1158950");
      assertThat(plain(result.cashUsd())).isEqualTo("0");
    }

    @Test
    @DisplayName("공용 현금이 회당 금액보다 많으면 새 돈 없이 현금으로만 산다")
    void cashCoversRound() {
      monthly("AAA", "10", "10", "10");
      dividends("AAA", dividend("AAA", LocalDate.of(2024, 4, 1), "20"));

      PortfolioEngine.Result result = engine.run(request(MAY, asset("AAA", "13000")).method(PortfolioMethod.DCA).build());

      assertThat(result.transactions()).extracting(tx -> tuple(plain(tx.getAmount()), plain(tx.getCashUsed())))
        .containsExactly(tuple("13000", null), tuple("0", "10"), tuple("0", "10"));
      assertThat(plain(result.totalInvestedKrw())).isEqualTo("13000");
      assertThat(plain(result.totalAssetKrw())).isEqualTo("39000");
    }

    @Test
    @DisplayName("기간 안에 산 것이 없으면 합 0 · 일별 가치 없음 · 지표 null 이고 평가일 기본 환율 날을 남긴다")
    void noPurchases() {
      // 첫 매수일 3월 9일 뒤로 일봉이 없어 회차 없음
      prices("AAA", candle("AAA", day(0), "10"), candle("AAA", day(1), "10"));
      given(marketData.getBulkFxRates(any())).willReturn(Map.of());

      PortfolioEngine.Result result = engine.run(PortfolioRequest.builder().dividendTaxRate(BigDecimal.ZERO).startDate(START).endDate(day(6))
        .assets(List.of(asset("AAA", "130000"))).method(PortfolioMethod.DCA).firstPurchaseDate(day(5))
        .periodEnd(PeriodEnd.SELL_AT_END).build());

      assertThat(result.transactions()).isEmpty();
      assertThat(result.performance().dailyValues()).isEmpty();
      assertThat(result.performance().metricsKrw()).isNull();
      assertThat(positions(result)).containsExactly(tuple("AAA", "130000", "0", "10", "0"));
      assertThat(plain(result.totalAssetKrw())).isEqualTo("0");
      assertThat(result.defaultFxDates()).containsExactly(day(6));
      assertThat(plain(result.currentFxRate())).isEqualTo("1350");
    }
  }

  @Nested
  @DisplayName("줄마다 한 번에 사기 · 적립식")
  class LineMethods {

    @Test
    @DisplayName("한 번에 사기 요청에서 적립식 줄은 요청의 적립식 주기로 회차마다 사고 나머지 줄은 첫 거래일에 한 번 산다")
    void dcaLineInLumpSumRequest() {
      monthly("AAA", "10", "20", "25");
      monthly("BBB", "50", "40", "100");

      PortfolioEngine.Result result = engine.run(request(MAY, asset("AAA", "130000"),
        planned("BBB", "260000", PortfolioStrategyType.DCA)).build());

      assertThat(trades(result)).containsExactly(
        tuple("AAA", TradeReason.BUY, START, "한 번에 매수", "10", "10", "130000"),
        tuple("BBB", TradeReason.DCA_BUY, START, "월정액", "50", "4", "260000"),
        tuple("BBB", TradeReason.DCA_BUY, APR, "월정액", "40", "5", "260000"),
        tuple("BBB", TradeReason.DCA_BUY, MAY, "월정액", "100", "2", "260000"));
      assertThat(result.positions()).extracting(PortfolioEngine.Position::strategyType)
        .containsExactly(PortfolioStrategyType.LUMP_SUM, PortfolioStrategyType.DCA);
      assertThat(plain(result.totalInvestedKrw())).isEqualTo("910000");
    }

    @Test
    @DisplayName("적립식 요청에서 한 번에 사기 줄은 첫 매수일과 상관없이 줄의 종목 첫 거래일에 금액 전부로 한 번만 산다")
    void lumpSumLineInDcaRequest() {
      monthly("AAA", "10", "20", "25");
      monthly("BBB", "50", "40", "100");

      PortfolioEngine.Result result = engine.run(request(MAY, planned("AAA", "130000", PortfolioStrategyType.LUMP_SUM),
        asset("BBB", "260000")).method(PortfolioMethod.DCA).firstPurchaseDate(APR).build());

      assertThat(trades(result)).containsExactly(
        tuple("AAA", TradeReason.BUY, START, "한 번에 매수", "10", "10", "130000"),
        tuple("BBB", TradeReason.DCA_BUY, APR, "월정액", "40", "5", "260000"),
        tuple("BBB", TradeReason.DCA_BUY, MAY, "월정액", "100", "2", "260000"));
      assertThat(result.positions()).extracting(PortfolioEngine.Position::strategyType)
        .containsExactly(PortfolioStrategyType.LUMP_SUM, PortfolioStrategyType.DCA);
    }
  }

  @Nested
  @DisplayName("줄마다 이동평균 · 밴드")
  class SignalLines {

    private static final LocalDate APR1 = LocalDate.of(2024, 4, 1);

    // 3월 5일 골든 크로스 · 3월 7일 데드 크로스, 3월 6일 시가 10, 3월 8일 시가 8 일봉은 고를 때만
    private void crossingWithOpens(boolean withMarch8) {
      List<OHLCPriceDto> head = List.of(candle("AAA", day(-3), "10"), candle("AAA", day(-2), "10"),
        candle("AAA", day(-1), "10"), candle("AAA", day(0), "10"), candle("AAA", day(1), "12.5"),
        bar("AAA", day(2), "10", "12.5", "10", "12.5"), candle("AAA", day(3), "7.5"));
      if (withMarch8) {
        prices("AAA", head, bar("AAA", day(4), "8", "8", "7.5", "7.5"));
      } else {
        prices("AAA", head);
      }
    }

    private static PortfolioAsset nextOpenCross() {
      return nextOpenCross("1300000");
    }

    // 다음 거래일 시가를 고른 짧은 2 · 긴 3 거래일 이동평균 교차 줄
    private static PortfolioAsset nextOpenCross(String amount) {
      return planned("AAA", amount, null, new PortfolioStrategy(PortfolioStrategyType.MA_CROSS, 2, 3, null, null,
        null, ExecutionTiming.NEXT_DAY_OPEN));
    }

    // 3월 5일 골든 크로스에 3월 6일 시가 10 으로 1000주, 3월 8일 데드 크로스에 3월 11일 시가 20 으로 판 일봉 앞부분
    // 2024년 이익 1300만원, 공제 뒤 22% 231만원 ÷ 1300 = 1776.92 달러를 2025년 5월 1일에 냄
    private static List<OHLCPriceDto> gainIn2024() {
      return List.of(candle("AAA", day(-3), "10"), candle("AAA", day(-2), "10"), candle("AAA", day(-1), "10"),
        candle("AAA", day(0), "10"), candle("AAA", day(1), "12.5"), bar("AAA", day(2), "10", "30", "10", "30"),
        candle("AAA", day(3), "30"), candle("AAA", day(4), "20"), candle("AAA", day(7), "20"));
    }

    @Test
    @DisplayName("납부일 시가에 판 돈으로 같은 날 양도세를 낸다")
    void openSaleOnDueDatePaysTax() {
      LocalDate apr30 = LocalDate.of(2025, 4, 30);
      LocalDate due = LocalDate.of(2025, 5, 1);
      // 3월 12일 골든 크로스에 3월 13일 시가 40 으로 다시 사고 2025년 4월 30일 데드 크로스에 납부일 시가 30 으로 팖
      prices("AAA", gainIn2024(), candle("AAA", day(8), "40"), bar("AAA", day(9), "40", "40", "40", "40"),
        candle("AAA", apr30, "10"), bar("AAA", due, "30", "30", "30", "30"));

      PortfolioEngine.Result result = engine.run(request(due, nextOpenCross("13000000")).capitalGainsTax(true).build());

      assertThat(result.transactions()).extracting(tx -> tuple(tx.getSymbol(), tx.getReason(), tx.tradedOn()))
        .containsExactly(tuple("AAA", TradeReason.STRATEGY_BUY, day(2)), tuple("AAA", TradeReason.STRATEGY_SELL, day(7)),
          tuple("AAA", TradeReason.STRATEGY_BUY, day(9)), tuple("AAA", TradeReason.STRATEGY_SELL, due),
          tuple(null, TradeReason.TAX_PAYMENT, due));
      // 500주 × 30 = 15000 달러에서 냄
      assertThat(plain(result.transactions().get(4).getTaxPaid())).isEqualTo("1776.92");
      assertThat(plain(result.cashUsd())).isEqualTo("13223.08");
    }

    @Test
    @DisplayName("납부일 시가 매수는 양도세를 낸 뒤 남은 줄 몫 전부로 산다")
    void openBuyOnDueDateAfterTax() {
      LocalDate apr30 = LocalDate.of(2025, 4, 30);
      LocalDate due = LocalDate.of(2025, 5, 1);
      // 2025년 4월 30일 골든 크로스에 납부일 시가 40 으로 삼
      prices("AAA", gainIn2024(), candle("AAA", apr30, "40"), bar("AAA", due, "40", "40", "40", "40"));

      PortfolioEngine.Result result = engine.run(request(due, nextOpenCross("13000000")).capitalGainsTax(true).build());

      assertThat(result.transactions()).extracting(tx -> tuple(tx.getSymbol(), tx.getReason(), tx.getDate(), tx.tradedOn()))
        .containsExactly(tuple("AAA", TradeReason.STRATEGY_BUY, day(1), day(2)),
          tuple("AAA", TradeReason.STRATEGY_SELL, day(4), day(7)), tuple(null, TradeReason.TAX_PAYMENT, due, due),
          tuple("AAA", TradeReason.STRATEGY_BUY, apr30, due));
      // 줄 몫 20000 달러에서 양도세 1776.92 달러를 낸 나머지
      assertThat(plain(result.transactions().get(2).getTaxPaid())).isEqualTo("1776.92");
      assertThat(plain(result.transactions().get(3).getCashUsed())).isEqualTo("18223.08");
      assertThat(plain(result.transactions().get(3).getShares())).isEqualTo("455.577");
      assertThat(plain(result.cashUsd())).isEqualTo("0");
    }

    @Test
    @DisplayName("다음 거래일 시가 주문은 다음 날짜에 신호 줄 일봉이 없으면 신호 줄의 다음 일봉 시가에 체결한다")
    void openOrderWaitsForLineCandle() {
      // AAA 는 3월 7일 데드 크로스 뒤 3월 11일 시가 8, BBB 는 3월 8일에도 일봉
      prices("AAA", List.of(candle("AAA", day(-3), "10"), candle("AAA", day(-2), "10"), candle("AAA", day(-1), "10"),
          candle("AAA", day(0), "10"), candle("AAA", day(1), "12.5"), bar("AAA", day(2), "10", "12.5", "10", "12.5"),
          candle("AAA", day(3), "7.5")),
        bar("AAA", day(7), "8", "8", "7.5", "7.5"));
      prices("BBB", candle("BBB", day(0), "10"), candle("BBB", day(4), "10"), candle("BBB", day(7), "10"));

      PortfolioEngine.Result result = engine.run(request(day(7), nextOpenCross(), asset("BBB", "1300000")).build());

      assertThat(result.transactions()).extracting(tx -> tuple(tx.getSymbol(), tx.getReason(), tx.getDate(), tx.tradedOn(),
          plain(tx.getPrice())))
        .containsExactly(tuple("BBB", TradeReason.BUY, day(0), day(0), "10"),
          tuple("AAA", TradeReason.STRATEGY_BUY, day(1), day(2), "10"),
          tuple("AAA", TradeReason.STRATEGY_SELL, day(3), day(7), "8"));
      assertThat(result.positions()).extracting(PortfolioEngine.Position::executionTiming)
        .containsExactly(ExecutionTiming.NEXT_DAY_OPEN, null);
    }

    @Test
    @DisplayName("다음 거래일 시가에 판 날이 배당락일이면 재투자를 켜도 그 배당은 현금으로 둔다")
    void dividendNotReinvestedOnOpenSaleDay() {
      crossingWithOpens(true);
      dividends("AAA", dividend("AAA", day(4), "1"));

      PortfolioEngine.Result result = engine.run(request(day(4), nextOpenCross()).reinvestDividends(true).build());

      assertThat(result.transactions()).extracting(StrategyTransaction::getReason)
        .containsExactly(TradeReason.STRATEGY_BUY, TradeReason.STRATEGY_SELL);
      assertThat(result.dividends()).extracting(paid -> plain(paid.amountUsd())).containsExactly("100");
      // 100주 × 시가 8 + 배당 100
      assertThat(plain(result.cashUsd())).isEqualTo("900");
    }

    @Test
    @DisplayName("다음 거래일 시가를 고르면 이동평균 교차 줄은 신호 다음 거래일 시가에 사고팔고 신호 난 날을 계획일로 남긴다")
    void crossLineAtNextOpen() {
      crossingWithOpens(true);

      PortfolioEngine.Result result = engine.run(request(day(4), nextOpenCross()).build());

      assertThat(trades(result)).containsExactly(
        tuple("AAA", TradeReason.STRATEGY_BUY, day(2), "골든 크로스", "10", "100", "1300000"),
        tuple("AAA", TradeReason.STRATEGY_SELL, day(4), "데드 크로스", "8", "-100", "0"));
      assertThat(result.transactions()).extracting(StrategyTransaction::getDate).containsExactly(day(1), day(3));
      assertThat(plain(result.cashUsd())).isEqualTo("800");
    }

    @Test
    @DisplayName("다음 거래일 시가에 판 날이 배당락일이면 전날까지 든 주식으로 배당을 받는다")
    void dividendOnOpenSaleDay() {
      crossingWithOpens(true);
      dividends("AAA", dividend("AAA", day(4), "1"));

      PortfolioEngine.Result result = engine.run(request(day(4), nextOpenCross()).build());

      assertThat(result.dividends()).extracting(paid -> tuple(paid.exDate(), plain(paid.amountUsd())))
        .containsExactly(tuple(day(4), "100"));
      assertThat(plain(result.cashUsd())).isEqualTo("900");
    }

    @Test
    @DisplayName("다음 거래일 시가를 고른 줄의 마지막 거래일 신호는 체결하지 않는다")
    void lastDaySignalNotFilled() {
      crossingWithOpens(false);

      PortfolioEngine.Result result = engine.run(request(day(3), nextOpenCross()).build());

      assertThat(trades(result)).containsExactly(
        tuple("AAA", TradeReason.STRATEGY_BUY, day(2), "골든 크로스", "10", "100", "1300000"));
      assertThat(positions(result)).containsExactly(tuple("AAA", "1300000", "100", "7.5", "975000"));
    }

    @Test
    @DisplayName("이동평균 교차 줄은 첫 골든 크로스에 줄 금액을 새로 넣어 사고 데드 크로스에 판 돈을 줄 몫으로 두어 회차 매수에 쓰지 않고 다음 골든 크로스에 전부로 산다")
    void crossLineKeepsItsOwnCash() {
      // 3월 11일 7.5 · 3월 12일 골든 크로스(12)
      prices("AAA", crossing("AAA"), candle("AAA", day(4), "7.5"), candle("AAA", day(7), "7.5"),
        candle("AAA", day(8), "12"));
      // BBB 매주 적립식(3월 4일 · 3월 11일), 3월 9일 배당락 주당 1달러
      prices("BBB", candle("BBB", day(0), "10"), candle("BBB", day(5), "10"), candle("BBB", day(7), "10"),
        candle("BBB", day(8), "10"));
      dividends("BBB", dividend("BBB", day(5), "1"));

      PortfolioEngine.Result result = engine.run(request(day(8), planned("AAA", "1300000", null, cross(2, 3)),
        asset("BBB", "1300000")).method(PortfolioMethod.DCA).frequency(DcaFrequency.WEEKLY).build());

      assertThat(trades(result)).containsExactly(
        tuple("BBB", TradeReason.DCA_BUY, day(0), "매주 정액", "10", "100", "1300000"),
        tuple("AAA", TradeReason.STRATEGY_BUY, day(1), "골든 크로스", "12.5", "80", "1300000"),
        tuple("AAA", TradeReason.STRATEGY_SELL, day(3), "데드 크로스", "7.5", "-80", "0"),
        tuple("BBB", TradeReason.DCA_BUY, day(7), "매주 정액", "10", "100", "1170000"),
        tuple("AAA", TradeReason.STRATEGY_BUY, day(8), "골든 크로스", "12", "50", "0"));
      // BBB 회차는 배당 100 달러만 쓰고 AAA 판 돈 600 달러는 다음 골든 크로스에 전부
      assertThat(result.transactions()).extracting(tx -> plain(tx.getCashUsed()))
        .containsExactly(null, null, null, "100", "600");
      assertThat(plain(result.transactions().get(2).getRealizedProfit())).isEqualTo("-400");
      // 첫 골든 크로스 전에는 AAA 줄 금액이 넣은 돈 · 평가에 없음
      assertThat(daily(result).getFirst()).isEqualTo(tuple(day(0), "1000", "1300000"));
      assertThat(result.startDate()).isEqualTo(day(0));
      assertThat(plain(result.totalInvestedKrw())).isEqualTo("3770000");
      assertThat(plain(result.cashUsd())).isEqualTo("0");
      assertThat(positions(result)).containsExactly(
        tuple("AAA", "1300000", "50", "12", "780000"), tuple("BBB", "1300000", "200", "10", "2600000"));
      assertThat(result.positions()).extracting(PortfolioEngine.Position::strategyType)
        .containsExactly(PortfolioStrategyType.MA_CROSS, PortfolioStrategyType.DCA);
    }

    @Test
    @DisplayName("신호 줄만 있으면 첫 매수 전 거래일은 첫 매수일에 넣은 돈을 현금으로 센다")
    void waitsInCashBeforeFirstSignal() {
      prices("AAA", crossing("AAA"));
      prices("BBB", candle("BBB", day(-3), "10"), candle("BBB", day(-2), "10"), candle("BBB", day(-1), "10"),
        candle("BBB", day(0), "10"), candle("BBB", day(1), "10"), candle("BBB", day(2), "12.5"), candle("BBB", day(3), "12.5"));

      PortfolioEngine.Result result = engine.run(request(day(3), planned("AAA", "1300000", null, cross(2, 3)),
        planned("BBB", "2600000", null, cross(2, 3))).build());

      // AAA 는 3월 5일, BBB 는 3월 6일에 삼, 3월 7일 AAA 80주는 7.5 에 팖
      assertThat(daily(result)).containsExactly(tuple(day(0), "1000", "1300000"), tuple(day(1), "1000", "1300000"),
        tuple(day(2), "3000", "3900000"), tuple(day(3), "2600", "3380000"));
    }

    @Test
    @DisplayName("리밸런싱은 신호 줄과 신호 줄 몫 현금을 빼고 나머지 줄을 나머지 줄끼리의 처음 비중으로 나누며 신호 줄 일봉이 없는 날에도 한다")
    void rebalanceSkipsSignalLine() {
      prices("AAA", crossing("AAA"));
      prices("BBB", candle("BBB", day(0), "10"), candle("BBB", APR1, "20"));
      prices("CCC", candle("CCC", day(0), "10"), candle("CCC", APR1, "10"));

      PortfolioEngine.Result result = engine.run(request(APR1, planned("AAA", "2600000", null, cross(2, 3)),
        asset("BBB", "1300000"), asset("CCC", "1300000")).rebalance(PortfolioRebalance.MONTHLY).build());

      // 4월 1일 BBB 2000 + CCC 1000 달러를 반씩, AAA 판 돈 1200 달러는 그대로
      assertThat(trades(result)).containsExactly(
        tuple("BBB", TradeReason.BUY, day(0), "한 번에 매수", "10", "100", "1300000"),
        tuple("CCC", TradeReason.BUY, day(0), "한 번에 매수", "10", "100", "1300000"),
        tuple("AAA", TradeReason.STRATEGY_BUY, day(1), "골든 크로스", "12.5", "160", "2600000"),
        tuple("AAA", TradeReason.STRATEGY_SELL, day(3), "데드 크로스", "7.5", "-160", "0"),
        tuple("BBB", TradeReason.REBALANCE_SELL, APR1, "리밸런싱 매도", "20", "-25", "0"),
        tuple("CCC", TradeReason.REBALANCE_BUY, APR1, "리밸런싱 매수", "10", "50", "0"));
      assertThat(plain(result.cashUsd())).isEqualTo("1200");
    }

    @Test
    @DisplayName("밴드 줄은 수정 종가가 위 선 위인 날 사고 아래 선 아래인 날 전량 팔며 신호 줄만 있으면 리밸런싱을 켜도 사고팔지 않는다")
    void bandLine() {
      prices("AAA", candle("AAA", day(-1), "10"), candle("AAA", day(0), "10"), candle("AAA", day(1), "12.5"),
        candle("AAA", day(2), "12.5"), candle("AAA", APR1, "10"));

      PortfolioEngine.Result result = engine.run(request(APR1, planned("AAA", "1300000", null, band(2, "0.05", "0.05")))
        .rebalance(PortfolioRebalance.MONTHLY).build());

      assertThat(trades(result)).containsExactly(
        tuple("AAA", TradeReason.STRATEGY_BUY, day(1), "밴드 위 매수", "12.5", "80", "1300000"),
        tuple("AAA", TradeReason.STRATEGY_SELL, APR1, "밴드 아래 매도", "10", "-80", "0"));
      assertThat(plain(result.cashUsd())).isEqualTo("800");
      assertThat(result.positions()).extracting(PortfolioEngine.Position::strategyType)
        .containsExactly(PortfolioStrategyType.MA_BAND);
    }

    @Test
    @DisplayName("밴드 줄도 익절 · 손절에 걸리면 판 돈을 줄 몫으로 두고 위 선 아래로 한 번 내려온 뒤 다시 위 선을 넘은 날 산다")
    void exitRuleWaitsForNextBuySignal() {
      // 3월 6일 위 선 위에서 익절, 3월 7일 위 선 위 · 3월 8일 위 선 아래 · 3월 9일 다시 위
      prices("AAA", candle("AAA", day(-1), "10"), candle("AAA", day(0), "10"), candle("AAA", day(1), "12.5"),
        bar("AAA", day(2), "13", "14.5", "13", "14"), candle("AAA", day(3), "16"), candle("AAA", day(4), "16"),
        candle("AAA", day(5), "22"));

      PortfolioEngine.Result result = engine.run(
        request(day(5), planned("AAA", "1300000", "0.1", band(2, "0.05", "0.5"))).build());

      assertThat(trades(result)).containsExactly(
        tuple("AAA", TradeReason.STRATEGY_BUY, day(1), "밴드 위 매수", "12.5", "80", "1300000"),
        tuple("AAA", TradeReason.TAKE_PROFIT, day(2), "10.0%익절", "13.75", "-80", "0"),
        tuple("AAA", TradeReason.STRATEGY_BUY, day(5), "밴드 위 매수", "22", "50", "0"));
      assertThat(plain(result.transactions().get(2).getCashUsed())).isEqualTo("1100");
      assertThat(plain(result.cashUsd())).isEqualTo("0");
    }

    @Test
    @DisplayName("양도세를 공용 현금으로 다 못 내면 신호 줄 몫에서 마저 내고 신호 줄은 남은 몫 전부로 다음 매수 신호에 산다")
    void taxFromSignalLineCash() {
      LocalDate due = LocalDate.of(2025, 5, 1);
      LocalDate next = LocalDate.of(2025, 5, 2);
      // 3월 5일 골든 크로스(12.5) · 3월 8일 데드 크로스(20) · 2025년 5월 2일 골든 크로스(40)
      prices("AAA", candle("AAA", day(-3), "10"), candle("AAA", day(-2), "10"), candle("AAA", day(-1), "10"),
        candle("AAA", day(0), "10"), candle("AAA", day(1), "12.5"), candle("AAA", day(2), "30"),
        candle("AAA", day(3), "30"), candle("AAA", day(4), "20"), candle("AAA", due, "20"), candle("AAA", next, "40"));
      prices("BBB", candle("BBB", day(0), "10"), candle("BBB", day(5), "10"), candle("BBB", due, "10"),
        candle("BBB", next, "10"));
      dividends("BBB", dividend("BBB", day(5), "1"));

      PortfolioEngine.Result result = engine.run(request(next, planned("AAA", "13000000", null, cross(2, 3)),
        asset("BBB", "1300000")).capitalGainsTax(true).build());

      assertThat(result.transactions()).extracting(tx -> tuple(tx.getSymbol(), tx.getReason(), tx.tradedOn()))
        .containsExactly(tuple("BBB", TradeReason.BUY, day(0)), tuple("AAA", TradeReason.STRATEGY_BUY, day(1)),
          tuple("AAA", TradeReason.STRATEGY_SELL, day(4)), tuple(null, TradeReason.TAX_PAYMENT, due),
          tuple("AAA", TradeReason.STRATEGY_BUY, next));
      // AAA 원가 1300만원 대비 2080만원, 공제 뒤 22% 116만 6천원 ÷ 1300 을 BBB 배당 100 달러와 AAA 판 돈 16000 달러에서
      assertThat(plain(result.transactions().get(3).getTaxPaid())).isEqualTo("896.92");
      assertThat(plain(result.transactions().get(4).getCashUsed())).isEqualTo("15203.08");
      assertThat(plain(result.cashUsd())).isEqualTo("0");
    }

    @Test
    @DisplayName("양도세가 신호 줄 몫을 다 쓰면 신호 줄은 다음 매수 신호에 사지 않는다")
    void taxTakesWholeSignalLineCash() {
      LocalDate due = LocalDate.of(2025, 5, 1);
      LocalDate next = LocalDate.of(2025, 5, 2);
      // BBB 는 3월 5일 90% 익절 뒤 4월 리밸런싱이 판 돈 전부로 다시 삼, AAA 는 2025년 5월 2일 골든 크로스(12)
      prices("BBB", candle("BBB", day(0), "10"), bar("BBB", day(1), "10", "19.5", "10", "19"),
        candle("BBB", APR1, "19"), candle("BBB", due, "19"), candle("BBB", next, "19"));
      prices("AAA", crossing("AAA"), candle("AAA", day(4), "7.5"), candle("AAA", due, "7.5"), candle("AAA", next, "12"));

      PortfolioEngine.Result result = engine.run(request(next, selling("BBB", "13000000", "0.9", null),
        planned("AAA", "1300000", null, cross(2, 3))).rebalance(PortfolioRebalance.MONTHLY).capitalGainsTax(true)
        .build());

      // 2024년 실현 이익 1170만원 - 52만원, 공제 뒤 22% 190만 9600원 가운데 현금 600 달러(AAA 판 돈)만 냄
      assertThat(result.transactions()).extracting(tx -> tuple(tx.getSymbol(), tx.getReason(), tx.tradedOn()))
        .containsExactly(tuple("BBB", TradeReason.BUY, day(0)), tuple("BBB", TradeReason.TAKE_PROFIT, day(1)),
          tuple("AAA", TradeReason.STRATEGY_BUY, day(1)), tuple("AAA", TradeReason.STRATEGY_SELL, day(3)),
          tuple("BBB", TradeReason.REBALANCE_BUY, APR1), tuple(null, TradeReason.TAX_PAYMENT, due));
      assertThat(plain(result.transactions().get(5).getTaxPaid())).isEqualTo("600");
      assertThat(plain(result.cashUsd())).isEqualTo("0");
      assertThat(result.positions()).extracting(position -> plain(position.shares())).containsExactly("1000", "0");
    }

    @Test
    @DisplayName("신호 매도 날이 기본 환율 날이면 양도세를 켰을 때만 기본 환율 날로 남긴다")
    void saleDefaultFxOnlyWithTax() {
      prices("AAA", crossing("AAA"), candle("AAA", day(4), "7.5"));
      // 3월 7일(데드 크로스) 환율 없음
      given(marketData.getBulkFxRates(any())).willReturn(Map.of(day(0).toString(), FX, day(1).toString(), FX,
        day(2).toString(), FX, day(4).toString(), FX));
      given(marketData.getFxRate(day(4).toString())).willReturn(new FxRateDto(day(4), FX));
      PortfolioRequest.PortfolioRequestBuilder request = PortfolioRequest.builder().dividendTaxRate(BigDecimal.ZERO).startDate(START).endDate(day(4))
        .assets(List.of(planned("AAA", "1300000", null, cross(2, 3))));

      assertThat(engine.run(request.build()).defaultFxDates()).isEmpty();
      assertThat(engine.run(request.capitalGainsTax(true).build()).defaultFxDates()).containsExactly(day(3));
    }
  }

  @Nested
  @DisplayName("배당")
  class Dividends {

    @Test
    @DisplayName("재투자하면 배당락일 전날까지 든 주식의 배당으로 같은 종목을 지급일 종가에 산다")
    void reinvestsAtPayDateClose() {
      prices("AAA", candle("AAA", day(0), "10"), candle("AAA", day(1), "11"), candle("AAA", day(2), "12.5"),
        candle("AAA", day(3), "12.5"));
      // 산 날 배당락은 받지 않고, 금액 없는 배당은 건너뜀
      dividends("AAA", dividend("AAA", day(0), "1"), dividend("AAA", day(1), null), dividend("AAA", day(2), "0.5"));

      PortfolioEngine.Result result = engine.run(request(day(3), asset("AAA", "1300000")).reinvestDividends(true).build());

      assertThat(trades(result)).containsExactly(
        tuple("AAA", TradeReason.BUY, day(0), "한 번에 매수", "10", "100", "1300000"),
        tuple("AAA", TradeReason.DIVIDEND_REINVESTMENT, day(2), "배당 재투자", "12.5", "4", "0"));
      assertThat(plain(result.transactions().get(1).getCashUsed())).isEqualTo("50");
      assertThat(result.dividends()).extracting(d -> plain(d.amountUsd())).containsExactly("50");
      assertThat(plain(result.cashUsd())).isEqualTo("0");
      // 104주 × 12.5
      assertThat(plain(result.totalAssetKrw())).isEqualTo("1690000");
    }

    @Test
    @DisplayName("지급일이 있으면 배당락일 전에 산 주식의 배당으로 지급일 종가에 재투자하고 그 사이 판 줄은 현금으로 둔다")
    void reinvestsOnPayDate() {
      prices("AAA", candle("AAA", day(0), "10"), candle("AAA", day(1), "11"), candle("AAA", day(2), "12.5"),
        candle("AAA", day(3), "12.5"));
      dividends("AAA", new DividendDto("AAA", day(1), day(2), null, new BigDecimal("0.5"), "USD", "test"));

      PortfolioEngine.Result held = engine.run(request(day(3), asset("AAA", "1300000")).reinvestDividends(true).build());
      // 배당락일 고가 11 이 10% 익절 기준가에 닿음
      PortfolioEngine.Result sold = engine.run(request(day(3), selling("AAA", "1300000", "0.1", null))
        .reinvestDividends(true).build());

      assertThat(trades(held).getLast()).isEqualTo(
        tuple("AAA", TradeReason.DIVIDEND_REINVESTMENT, day(2), "배당 재투자", "12.5", "4", "0"));
      assertThat(held.dividends()).extracting(d -> d.exDate()).containsExactly(day(1));
      assertThat(sold.transactions()).extracting(StrategyTransaction::getReason)
        .containsExactly(TradeReason.BUY, TradeReason.TAKE_PROFIT);
      assertThat(plain(sold.cashUsd())).isEqualTo("1150");
    }

    @Test
    @DisplayName("배당락일이 거래일이 아니면 다음 거래일 종가에 같은 날 환율로 재투자하고 받은 배당은 배당락일 환율로 남긴다")
    void reinvestsAtNextTradingDayFx() {
      LocalDate saturday = day(5);
      LocalDate monday = day(7);
      prices("AAA", candle("AAA", day(0), "10"), candle("AAA", monday, "12.5"));
      dividends("AAA", dividend("AAA", saturday, "1"));
      given(marketData.getBulkFxRates(any())).willReturn(Map.of(day(0).toString(), FX,
        saturday.toString(), new BigDecimal("1320"), monday.toString(), new BigDecimal("1340")));
      given(marketData.getFxRate(monday.toString())).willReturn(new FxRateDto(monday, new BigDecimal("1340")));

      PortfolioEngine.Result result = engine.run(PortfolioRequest.builder().dividendTaxRate(BigDecimal.ZERO).startDate(START).endDate(monday)
        .assets(List.of(asset("AAA", "1300000"))).reinvestDividends(true).build());

      StrategyTransaction reinvestment = result.transactions().get(1);
      assertThat(tuple(reinvestment.getReason(), reinvestment.getDate(), reinvestment.tradedOn(),
        plain(reinvestment.getShares()), plain(reinvestment.getFxRate()), reinvestment.getDefaultFxDate()))
        .isEqualTo(tuple(TradeReason.DIVIDEND_REINVESTMENT, saturday, monday, "8", "1340", null));
      assertThat(result.dividends()).extracting(d -> tuple(d.exDate(), plain(d.amountUsd()), plain(d.fxRate())))
        .containsExactly(tuple(saturday, "100", "1320"));
    }

    @Test
    @DisplayName("배당락일에 배당을 준 종목 일봉이 없으면 그 종목의 다음 거래일 종가에 재투자한다")
    void reinvestsAtOwnNextTradingDay() {
      prices("AAA", candle("AAA", day(0), "10"), candle("AAA", day(2), "10"));
      prices("BBB", candle("BBB", day(0), "20"), candle("BBB", day(1), "20"), candle("BBB", day(2), "20"));
      dividends("AAA", dividend("AAA", day(1), "1"));

      PortfolioEngine.Result result = engine.run(request(day(2), asset("AAA", "1300000"), asset("BBB", "1300000"))
        .reinvestDividends(true).build());

      assertThat(result.transactions()).extracting(StrategyTransaction::getReason)
        .containsExactly(TradeReason.BUY, TradeReason.BUY, TradeReason.DIVIDEND_REINVESTMENT);
      assertThat(result.transactions().getLast().tradedOn()).isEqualTo(day(2));
      assertThat(plain(result.transactions().getLast().getShares())).isEqualTo("10");
      assertThat(plain(result.cashUsd())).isEqualTo("0");
      assertThat(plain(result.totalAssetKrw())).isEqualTo("2730000");
    }

    @Test
    @DisplayName("마지막 일봉 뒤 평가일까지의 배당락일 배당도 현금으로 받는다")
    void receivesDividendAfterLastCandle() {
      prices("AAA", candle("AAA", day(0), "10"), candle("AAA", day(1), "10"));
      dividends("AAA", dividend("AAA", day(3), "1"));

      PortfolioEngine.Result result = engine.run(request(day(3), asset("AAA", "1300000")).build());

      assertThat(result.dividends()).extracting(PortfolioEngine.Dividend::exDate).containsExactly(day(3));
      assertThat(daily(result)).containsExactly(
        tuple(day(0), "1000", "1300000"), tuple(day(1), "1000", "1300000"), tuple(day(3), "1100", "1430000"));
    }
  }

  @Nested
  @DisplayName("기간 끝 · 양도세 · 환율")
  class PeriodEndAndTax {

    @Test
    @DisplayName("슬리피지가 있으면 사고팔 때 체결가가 불리하게 움직이고 배당 재투자와 평가는 종가 그대로다")
    void slippage() {
      prices("AAA", candle("AAA", day(0), "10"), candle("AAA", day(1), "10"), candle("AAA", day(2), "12"));
      dividends("AAA", dividend("AAA", day(1), "0.5"));
      PortfolioRequest.PortfolioRequestBuilder request = request(day(2), asset("AAA", "1313000"))
        .slippageRate(new BigDecimal("0.01")).reinvestDividends(true);

      PortfolioEngine.Result held = engine.run(request.build());
      PortfolioEngine.Result sold = engine.run(request.periodEnd(PeriodEnd.SELL_AT_END).build());

      // 1010달러 ÷ 10.1달러 = 100주, 배당 50달러 ÷ 10달러 = 5주
      assertThat(held.transactions()).extracting(tx -> tuple(tx.getReason(), plain(tx.getPrice()), plain(tx.getShares())))
        .containsExactly(tuple(TradeReason.BUY, "10.1", "100"), tuple(TradeReason.DIVIDEND_REINVESTMENT, "10", "5"));
      assertThat(plain(held.stockValueKrw())).isEqualTo("1638000");
      assertThat(sold.transactions()).last().satisfies(sale -> {
        assertThat(sale.getPrice()).isEqualByComparingTo("11.88");
        assertThat(sale.getProceeds()).isEqualByComparingTo("1247.4");
      });
    }

    @Test
    @DisplayName("기간 끝에 팔면 종목마다 일봉이 있는 마지막 거래일 종가에 전량 팔고 판 돈은 현금으로 남긴다")
    void sellsEachAtItsLastTradingDay() {
      prices("AAA", candle("AAA", day(0), "10"), candle("AAA", day(1), "11"), candle("AAA", day(2), "12"));
      prices("BBB", candle("BBB", day(0), "20"), candle("BBB", day(1), "30"));

      PortfolioEngine.Result result = engine.run(request(day(2), asset("AAA", "1300000"), asset("BBB", "2600000"))
        .tradingFeeRate(new BigDecimal("0.01")).periodEnd(PeriodEnd.SELL_AT_END).build());

      assertThat(trades(result)).containsExactly(
        tuple("AAA", TradeReason.BUY, day(0), "한 번에 매수", "10", "99", "1300000"),
        tuple("BBB", TradeReason.BUY, day(0), "한 번에 매수", "20", "99", "2600000"),
        tuple("BBB", TradeReason.PERIOD_END_SALE, day(1), "기간 끝 매도", "30", "-99", "0"),
        tuple("AAA", TradeReason.PERIOD_END_SALE, day(2), "기간 끝 매도", "12", "-99", "0"));
      assertThat(result.transactions()).extracting(tx -> plain(tx.getRealizedProfit()))
        .containsExactly(null, null, "940.3", "176.12");
      assertThat(daily(result)).containsExactly(
        tuple(day(0), "2970", "3861000"), tuple(day(1), "4029.3", "5238090"), tuple(day(2), "4116.42", "5351346"));
      assertThat(positions(result)).containsExactly(
        tuple("AAA", "1300000", "0", "12", "0"), tuple("BBB", "2600000", "0", "30", "0"));
      assertThat(plain(result.cashUsd())).isEqualTo("4116.42");
      assertThat(plain(result.stockValueKrw())).isEqualTo("0");
      assertThat(plain(result.totalAssetKrw())).isEqualTo("5351346");
    }

    @Test
    @DisplayName("먼저 판 종목의 양도세는 판 종목 원가로 셈해 다음 해 5월 첫 거래일에 공용 현금에서 낸다")
    void paysTaxFromSharedCash() {
      LocalDate june = LocalDate.of(2024, 6, 3);
      LocalDate due = LocalDate.of(2025, 5, 1);
      LocalDate end = LocalDate.of(2025, 5, 2);
      prices("AAA", candle("AAA", START, "5"), candle("AAA", due, "5"), candle("AAA", end, "5"));
      prices("BBB", candle("BBB", START, "10"), candle("BBB", june, "30"));

      PortfolioEngine.Result result = engine.run(request(end, asset("AAA", "1300000"), asset("BBB", "3900000"))
        .periodEnd(PeriodEnd.SELL_AT_END).capitalGainsTax(true).build());

      assertThat(result.transactions()).extracting(tx -> tuple(tx.getSymbol(), tx.getReason(), tx.tradedOn()))
        .containsExactly(tuple("AAA", TradeReason.BUY, START), tuple("BBB", TradeReason.BUY, START),
          tuple("BBB", TradeReason.PERIOD_END_SALE, june), tuple(null, TradeReason.TAX_PAYMENT, due),
          tuple("AAA", TradeReason.PERIOD_END_SALE, end));
      // BBB 원가 390만원 대비 1170만원, 공제 뒤 22% 116만 6천원 ÷ 1300
      assertThat(plain(result.transactions().get(3).getTaxPaid())).isEqualTo("896.92");
      assertThat(result.taxPayments().paidKrw()).containsOnlyKeys(2024);
      assertThat(plain(result.taxPayments().paidKrw().get(2024))).isEqualTo("1166000");
      assertThat(result.taxPayments().dueDates()).containsEntry(2024, due);
      assertThat(plain(result.cashUsd())).isEqualTo("9103.08");
    }

    @Test
    @DisplayName("환율을 비우면 날마다 시장 환율로 사고 평가일 환율로 평가하며 기본 환율로 산 날을 남긴다")
    void marketFx() {
      prices("AAA", candle("AAA", day(0), "10"), candle("AAA", day(1), "10"), candle("AAA", day(2), "10"));
      prices("BBB", candle("BBB", day(1), "20"), candle("BBB", day(2), "20"));
      given(marketData.getBulkFxRates(any())).willReturn(Map.of(day(0).toString(), FX, day(2).toString(),
        new BigDecimal("1400")));
      given(marketData.getFxRate(day(2).toString())).willReturn(new FxRateDto(day(2), new BigDecimal("1400")));

      PortfolioEngine.Result result = engine.run(PortfolioRequest.builder().dividendTaxRate(BigDecimal.ZERO).startDate(START).endDate(day(2))
        .assets(List.of(asset("AAA", "1300000"), asset("BBB", "1350000"))).build());

      assertThat(result.transactions()).extracting(tx -> tuple(tx.getSymbol(), plain(tx.getFxRate()), plain(tx.getShares())))
        .containsExactly(tuple("AAA", "1300", "100"), tuple("BBB", "1350", "50"));
      assertThat(result.defaultFxDates()).containsExactly(day(1));
      assertThat(plain(result.currentFxRate())).isEqualTo("1400");
      assertThat(plain(result.totalAssetKrw())).isEqualTo("2800000");
      // 기본 환율 날은 앞 시장 환율로 평가
      assertThat(result.performance().dailyValues()).extracting(DailyValue::valueKrw)
        .extracting(BigDecimal::toPlainString).containsExactly("1300000", "2600000", "2800000");
    }
  }

  @Nested
  @DisplayName("리밸런싱")
  class Rebalance {

    private static final LocalDate DEC = LocalDate.of(2024, 12, 31);
    private static final LocalDate JAN2 = LocalDate.of(2025, 1, 2);
    private static final LocalDate JAN3 = LocalDate.of(2025, 1, 3);
    private static final LocalDate APR1 = LocalDate.of(2024, 4, 1);
    private static final LocalDate APR2 = LocalDate.of(2024, 4, 2);

    @Test
    @DisplayName("매년이면 처음 매수한 해 다음 해부터 해마다 한 번 처음 비중을 목표로 넘는 종목을 먼저 팔고 모자란 종목을 판 돈으로 산다")
    void yearly() {
      prices("AAA", candle("AAA", START, "10"), candle("AAA", DEC, "10"), candle("AAA", JAN2, "10"),
        candle("AAA", JAN3, "11"));
      prices("BBB", candle("BBB", START, "10"), candle("BBB", DEC, "25"), candle("BBB", JAN2, "25"),
        candle("BBB", JAN3, "25"));

      PortfolioEngine.Result result = engine.run(request(JAN3, asset("AAA", "780000"), asset("BBB", "520000"))
        .rebalance(PortfolioRebalance.YEARLY).build());

      // 1월 2일 600 + 1000 달러를 60 : 40 인 960 · 640 달러로
      assertThat(trades(result)).containsExactly(
        tuple("AAA", TradeReason.BUY, START, "한 번에 매수", "10", "60", "780000"),
        tuple("BBB", TradeReason.BUY, START, "한 번에 매수", "10", "40", "520000"),
        tuple("BBB", TradeReason.REBALANCE_SELL, JAN2, "리밸런싱 매도", "25", "-14.4", "0"),
        tuple("AAA", TradeReason.REBALANCE_BUY, JAN2, "리밸런싱 매수", "10", "36", "0"));
      // 판 몫의 원가 400 × 14.4 ÷ 40 달러
      StrategyTransaction sale = result.transactions().get(2);
      assertThat(tuple(plain(sale.getProceeds()), plain(sale.getRealizedProfit()))).isEqualTo(tuple("360", "216"));
      assertThat(plain(result.transactions().get(3).getCashUsed())).isEqualTo("360");
      assertThat(positions(result)).containsExactly(
        tuple("AAA", "780000", "96", "11", "1372800"), tuple("BBB", "520000", "25.6", "25", "832000"));
      assertThat(plain(result.totalInvestedKrw())).isEqualTo("1300000");
      assertThat(plain(result.cashUsd())).isEqualTo("0");
      assertThat(plain(result.totalAssetKrw())).isEqualTo("2204800");
    }

    @Test
    @DisplayName("적립식 줄이 섞이면 목표 비중은 줄마다 지금까지 넣기로 한 금액이라 값이 그대로면 사고팔지 않는다")
    void dcaLineTargetsContributedAmount() {
      monthly("AAA", "10", "10", "10");
      monthly("BBB", "10", "10", "10");

      // 한 번에 13만원 · 매달 13만원, 5월 리밸런싱 때 넣기로 한 금액은 13만 : 26만 또는 39만이라 1 : 1 로 맞추지 않음
      PortfolioEngine.Result result = engine.run(request(MAY, asset("AAA", "130000"),
        planned("BBB", "130000", PortfolioStrategyType.DCA)).rebalance(PortfolioRebalance.MONTHLY).build());

      assertThat(trades(result)).containsExactly(
        tuple("AAA", TradeReason.BUY, START, "한 번에 매수", "10", "10", "130000"),
        tuple("BBB", TradeReason.DCA_BUY, START, "월정액", "10", "10", "130000"),
        tuple("BBB", TradeReason.DCA_BUY, APR, "월정액", "10", "10", "130000"),
        tuple("BBB", TradeReason.DCA_BUY, MAY, "월정액", "10", "10", "130000"));
    }

    @Test
    @DisplayName("분기마다면 모든 종목의 처음 매수가 끝난 다음 분기부터 종목이 모두 일봉이 있는 첫 날 리밸런싱한다")
    void quarterlyAfterAllBought() {
      LocalDate july1 = LocalDate.of(2024, 7, 1);
      LocalDate july2 = LocalDate.of(2024, 7, 2);
      // BBB 는 4월 1일 상장, 7월 1일 일봉 없음
      prices("AAA", candle("AAA", START, "10"), candle("AAA", APR1, "20"), candle("AAA", july1, "20"),
        candle("AAA", july2, "20"));
      prices("BBB", candle("BBB", APR1, "10"), candle("BBB", july2, "40"));

      PortfolioEngine.Result result = engine.run(request(july2, asset("AAA", "1300000"), asset("BBB", "1300000"))
        .rebalance(PortfolioRebalance.QUARTERLY).build());

      assertThat(trades(result)).containsExactly(
        tuple("AAA", TradeReason.BUY, START, "한 번에 매수", "10", "100", "1300000"),
        tuple("BBB", TradeReason.BUY, APR1, "한 번에 매수", "10", "100", "1300000"),
        tuple("BBB", TradeReason.REBALANCE_SELL, july2, "리밸런싱 매도", "40", "-25", "0"),
        tuple("AAA", TradeReason.REBALANCE_BUY, july2, "리밸런싱 매수", "20", "50", "0"));
    }

    @Test
    @DisplayName("매달이면 공용 현금까지 목표에 넣어 새 돈 없이 사고 목표와 1달러 미만 차이인 종목은 건너뛰며 남은 현금은 그대로 둔다")
    void monthlyWithSharedCash() {
      prices("AAA", candle("AAA", START, "10"), candle("AAA", APR1, "11.99"));
      prices("BBB", candle("BBB", START, "10"), candle("BBB", APR1, "10"));
      // 주당 2달러 × 100주 = 200달러 현금
      dividends("BBB", dividend("BBB", LocalDate.of(2024, 3, 5), "2"));

      PortfolioEngine.Result result = engine.run(request(APR1, asset("AAA", "1300000"), asset("BBB", "1300000"))
        .rebalance(PortfolioRebalance.MONTHLY).build());

      // 1199 + 1000 + 200 달러의 반 1199.5 달러, AAA 는 0.5 달러 모자라 건너뜀
      assertThat(trades(result)).containsExactly(
        tuple("AAA", TradeReason.BUY, START, "한 번에 매수", "10", "100", "1300000"),
        tuple("BBB", TradeReason.BUY, START, "한 번에 매수", "10", "100", "1300000"),
        tuple("BBB", TradeReason.REBALANCE_BUY, APR1, "리밸런싱 매수", "10", "19.95", "0"));
      assertThat(plain(result.transactions().get(2).getCashUsed())).isEqualTo("199.5");
      assertThat(plain(result.totalInvestedKrw())).isEqualTo("2600000");
      assertThat(plain(result.cashUsd())).isEqualTo("0.5");
      assertThat(positions(result)).containsExactly(
        tuple("AAA", "1300000", "100", "11.99", "1558700"), tuple("BBB", "1300000", "119.95", "10", "1559350"));
      assertThat(plain(result.totalAssetKrw())).isEqualTo("3118700");
    }

    @Test
    @DisplayName("수수료가 있으면 판 돈에서 매도 수수료를 빼고 모자란 종목은 남은 현금만큼만 산다")
    void fees() {
      prices("AAA", candle("AAA", START, "10"), candle("AAA", APR1, "20"));
      prices("BBB", candle("BBB", START, "10"), candle("BBB", APR1, "10"));

      PortfolioEngine.Result result = engine.run(request(APR1, asset("AAA", "1300000"), asset("BBB", "1300000"))
        .tradingFeeRate(new BigDecimal("0.01")).rebalance(PortfolioRebalance.MONTHLY).build());

      // 1980 + 990 달러의 반 1485 달러, AAA 495 달러어치를 팔아 490.05 달러
      assertThat(trades(result)).containsExactly(
        tuple("AAA", TradeReason.BUY, START, "한 번에 매수", "10", "99", "1300000"),
        tuple("BBB", TradeReason.BUY, START, "한 번에 매수", "10", "99", "1300000"),
        tuple("AAA", TradeReason.REBALANCE_SELL, APR1, "리밸런싱 매도", "20", "-24.75", "0"),
        tuple("BBB", TradeReason.REBALANCE_BUY, APR1, "리밸런싱 매수", "10", "48.515", "0"));
      StrategyTransaction sale = result.transactions().get(2);
      // 판 몫의 원가 1000 × 24.75 ÷ 99 달러
      assertThat(tuple(plain(sale.getFee()), plain(sale.getProceeds()), plain(sale.getRealizedProfit())))
        .isEqualTo(tuple("4.95", "490.05", "240.05"));
      StrategyTransaction buy = result.transactions().get(3);
      assertThat(tuple(plain(buy.getFee()), plain(buy.getCashUsed()))).isEqualTo(tuple("4.9", "490.05"));
      assertThat(plain(result.cashUsd())).isEqualTo("0");
    }

    @Test
    @DisplayName("시장 환율이면 리밸런싱과 기간 끝 매도를 거래일 환율로 사고판다")
    void marketFx() {
      LocalDate april3 = LocalDate.of(2024, 4, 3);
      prices("AAA", candle("AAA", START, "10"), candle("AAA", APR1, "20"), candle("AAA", APR2, "20"));
      prices("BBB", candle("BBB", START, "10"), candle("BBB", APR1, "10"), candle("BBB", APR2, "10"));
      given(marketData.getBulkFxRates(any())).willReturn(Map.of(START.toString(), FX,
        APR1.toString(), new BigDecimal("1400"), APR2.toString(), new BigDecimal("1450")));
      given(marketData.getFxRate(april3.toString())).willReturn(new FxRateDto(april3, new BigDecimal("1500")));

      PortfolioEngine.Result result = engine.run(PortfolioRequest.builder().dividendTaxRate(BigDecimal.ZERO).startDate(START).endDate(april3)
        .assets(List.of(asset("AAA", "1300000"), asset("BBB", "1300000"))).rebalance(PortfolioRebalance.MONTHLY)
        .periodEnd(PeriodEnd.SELL_AT_END).build());

      assertThat(result.transactions())
        .extracting(tx -> tuple(tx.getSymbol(), tx.getReason(), tx.tradedOn(), plain(tx.getShares()), plain(tx.getFxRate())))
        .containsExactly(
          tuple("AAA", TradeReason.BUY, START, "100", "1300"),
          tuple("BBB", TradeReason.BUY, START, "100", "1300"),
          tuple("AAA", TradeReason.REBALANCE_SELL, APR1, "-25", "1400"),
          tuple("BBB", TradeReason.REBALANCE_BUY, APR1, "50", "1400"),
          tuple("AAA", TradeReason.PERIOD_END_SALE, APR2, "-75", "1450"),
          tuple("BBB", TradeReason.PERIOD_END_SALE, APR2, "-150", "1450"));
      assertThat(plain(result.currentFxRate())).isEqualTo("1500");
      assertThat(result.defaultFxDates()).isEmpty();
    }

    @Test
    @DisplayName("리밸런싱 날 납부일이 지난 남은 양도세는 넘는 종목을 판 돈에서 먼저 내고 남은 공용 현금으로 모자란 종목을 산다")
    void paysDueTaxBeforeRebalanceBuy() {
      LocalDate due = LocalDate.of(2026, 5, 1);
      prices("AAA", candle("AAA", START, "10"), candle("AAA", JAN2, "10"), candle("AAA", due, "12"));
      prices("BBB", candle("BBB", START, "10"), candle("BBB", JAN2, "25"), candle("BBB", due, "25"));

      PortfolioEngine.Result result = engine.run(request(due, asset("AAA", "7800000"), asset("BBB", "5200000"))
        .rebalance(PortfolioRebalance.YEARLY).capitalGainsTax(true).build());

      // 2025년 1월 2일 BBB 3600 달러어치를 팔아 실현 이익 280만 8천원, 판 돈은 모두 AAA 를 사는 데 써 납부일 현금 0
      assertThat(result.transactions()).extracting(tx -> tuple(tx.getSymbol(), tx.getReason(), tx.tradedOn()))
        .containsExactly(tuple("AAA", TradeReason.BUY, START), tuple("BBB", TradeReason.BUY, START),
          tuple("BBB", TradeReason.REBALANCE_SELL, JAN2), tuple("AAA", TradeReason.REBALANCE_BUY, JAN2),
          tuple("AAA", TradeReason.REBALANCE_SELL, due), tuple(null, TradeReason.TAX_PAYMENT, due),
          tuple("BBB", TradeReason.REBALANCE_BUY, due));
      // 공제 뒤 30만 8천원의 22% 6만 7,760원 ÷ 1300, AAA 768 달러 판 돈에서 내고 남은 돈으로 BBB
      assertThat(plain(result.transactions().get(5).getTaxPaid())).isEqualTo("52.12");
      assertThat(plain(result.transactions().get(6).getCashUsed())).isEqualTo("715.88");
      assertThat(result.taxPayments().paidKrw()).containsOnlyKeys(2025);
      assertThat(plain(result.taxPayments().paidKrw().get(2025))).isEqualTo("67760");
      assertThat(plain(result.cashUsd())).isEqualTo("0");
    }

    @Test
    @DisplayName("리밸런싱 날 현금으로 다 못 낸 양도세를 넘는 종목을 판 돈에서 마저 내도 리밸런싱 날 납부 줄은 하나다")
    void mergesRebalanceDayTaxPayments() {
      LocalDate june = LocalDate.of(2025, 6, 2);
      LocalDate due = LocalDate.of(2026, 5, 1);
      prices("AAA", candle("AAA", START, "10"), candle("AAA", JAN2, "10"), candle("AAA", june, "10"),
        candle("AAA", due, "12"));
      prices("BBB", candle("BBB", START, "10"), candle("BBB", JAN2, "25"), candle("BBB", due, "25"));
      // 960주 × 0.02 달러 = 19.2 달러 현금
      dividends("AAA", dividend("AAA", june, "0.02"));

      PortfolioEngine.Result result = engine.run(request(due, asset("AAA", "7800000"), asset("BBB", "5200000"))
        .rebalance(PortfolioRebalance.YEARLY).capitalGainsTax(true).build());

      assertThat(result.transactions()).extracting(tx -> tuple(tx.getSymbol(), tx.getReason(), tx.tradedOn()))
        .containsExactly(tuple("AAA", TradeReason.BUY, START), tuple("BBB", TradeReason.BUY, START),
          tuple("BBB", TradeReason.REBALANCE_SELL, JAN2), tuple("AAA", TradeReason.REBALANCE_BUY, JAN2),
          tuple(null, TradeReason.TAX_PAYMENT, due), tuple("AAA", TradeReason.REBALANCE_SELL, due),
          tuple("BBB", TradeReason.REBALANCE_BUY, due));
      // 현금 19.2 달러 + AAA 768 달러 판 돈에서 32.92 달러
      assertThat(plain(result.transactions().get(4).getTaxPaid())).isEqualTo("52.12");
      assertThat(plain(result.transactions().get(6).getCashUsed())).isEqualTo("735.08");
      assertThat(plain(result.taxPayments().paidKrw().get(2025))).isEqualTo("67760");
      assertThat(plain(result.cashUsd())).isEqualTo("0");
    }

    @Test
    @DisplayName("리밸런싱 매도 날이 기본 환율 날이면 양도세를 켰을 때만 그 매도를 기본 환율 날로 남기고, 기간 끝 매도는 평가일 환율로 바꿔 남기지 않는다")
    void saleDefaultFxOnlyWithTax() {
      LocalDate april3 = LocalDate.of(2024, 4, 3);
      prices("AAA", candle("AAA", START, "10"), candle("AAA", APR1, "20"), candle("AAA", APR2, "20"));
      prices("BBB", candle("BBB", START, "10"), candle("BBB", APR1, "10"), candle("BBB", APR2, "10"));
      // 4월 1일 · 2일 환율 없음
      given(marketData.getBulkFxRates(any())).willReturn(Map.of(START.toString(), FX));
      given(marketData.getFxRate(april3.toString())).willReturn(new FxRateDto(april3, new BigDecimal("1500")));
      PortfolioRequest.PortfolioRequestBuilder request = PortfolioRequest.builder().dividendTaxRate(BigDecimal.ZERO).startDate(START).endDate(april3)
        .assets(List.of(asset("AAA", "1300000"), asset("BBB", "1300000"))).rebalance(PortfolioRebalance.MONTHLY)
        .periodEnd(PeriodEnd.SELL_AT_END);

      PortfolioEngine.Result off = engine.run(request.build());
      PortfolioEngine.Result on = engine.run(request.capitalGainsTax(true).build());

      assertThat(off.transactions()).extracting(tx -> tuple(tx.getReason(), tx.getDefaultFxDate())).containsExactly(
        tuple(TradeReason.BUY, null), tuple(TradeReason.BUY, null), tuple(TradeReason.REBALANCE_SELL, null),
        tuple(TradeReason.REBALANCE_BUY, APR1), tuple(TradeReason.PERIOD_END_SALE, null),
        tuple(TradeReason.PERIOD_END_SALE, null));
      assertThat(off.defaultFxDates()).containsExactly(APR1);
      assertThat(on.transactions()).extracting(tx -> tuple(tx.getReason(), tx.getDefaultFxDate())).containsExactly(
        tuple(TradeReason.BUY, null), tuple(TradeReason.BUY, null), tuple(TradeReason.REBALANCE_SELL, APR1),
        tuple(TradeReason.REBALANCE_BUY, APR1), tuple(TradeReason.PERIOD_END_SALE, null),
        tuple(TradeReason.PERIOD_END_SALE, null));
      assertThat(on.transactions().getLast().getFxRate()).isEqualByComparingTo("1500");
      assertThat(on.defaultFxDates()).containsExactly(APR1);
    }

    @Test
    @DisplayName("기간 끝에 팔면 종목의 마지막 거래일에는 리밸런싱하지 않는다")
    void notOnPeriodEndSaleDay() {
      prices("AAA", candle("AAA", START, "10"), candle("AAA", JAN2, "20"));
      prices("BBB", candle("BBB", START, "10"), candle("BBB", JAN2, "10"));

      PortfolioEngine.Result result = engine.run(request(JAN2, asset("AAA", "1300000"), asset("BBB", "1300000"))
        .rebalance(PortfolioRebalance.YEARLY).periodEnd(PeriodEnd.SELL_AT_END).build());

      assertThat(result.transactions()).extracting(StrategyTransaction::getReason).containsExactly(
        TradeReason.BUY, TradeReason.BUY, TradeReason.PERIOD_END_SALE, TradeReason.PERIOD_END_SALE);
    }
  }

  @Nested
  @DisplayName("양도세 낼 현금이 모자랄 때 판매 방식")
  class TaxSaleMethods {

    private static final LocalDate DUE = LocalDate.of(2025, 5, 1);

    // AAA · BBB 는 시작일 10 달러에 100주씩, SIG 는 3월 5일 골든 크로스(12.5)에 80주 · 3월 8일 데드 크로스(50)에 팔아 390만원 이익 · 3월 10일 골든 크로스(80)에 판 돈 전부로 50주
    // 납부일(2025년 5월 1일) 현금 0 · 양도세 30만 8천원 ÷ 1300 = 236.92 달러, SIG 는 납부일 80 달러면 평가 손익 0, BBB 를 비우면 납부일 일봉 없음
    private PortfolioRequest.PortfolioRequestBuilder scenario(PortfolioTaxSale taxSale, String aaa, String bbb, String sig,
                                                              Integer... orders) {
      prices("AAA", candle("AAA", START, "10"), candle("AAA", DUE, aaa));
      if (bbb == null) {
        prices("BBB", candle("BBB", START, "10"));
      } else {
        prices("BBB", candle("BBB", START, "10"), candle("BBB", DUE, bbb));
      }
      prices("SIG", List.of(candle("SIG", day(-3), "10"), candle("SIG", day(-2), "10"), candle("SIG", day(-1), "10"),
          candle("SIG", day(0), "10"), candle("SIG", day(1), "12.5"), candle("SIG", day(2), "100"),
          candle("SIG", day(3), "60"), candle("SIG", day(4), "50"), candle("SIG", day(5), "60"),
          candle("SIG", day(6), "80")),
        candle("SIG", DUE, sig));
      Integer[] order = orders.length == 0 ? new Integer[3] : orders;
      return request(DUE, ordered("AAA", null, order[0]), ordered("BBB", null, order[1]),
        ordered("SIG", cross(2, 3), order[2])).capitalGainsTax(true).taxSale(taxSale);
    }

    private PortfolioEngine.Result run(PortfolioTaxSale taxSale, String aaa, String bbb, Integer... orders) {
      return engine.run(scenario(taxSale, aaa, bbb, "80", orders).build());
    }

    private static PortfolioAsset ordered(String symbol, PortfolioStrategy strategy, Integer order) {
      return new PortfolioAsset(symbol, new BigDecimal("1300000"), null, null, null, strategy, order);
    }

    // 납부일 거래의 종목 · 이유 · 주식 수
    private static List<Tuple> dueTrades(PortfolioEngine.Result result) {
      return result.transactions().stream()
        .filter(tx -> tx.tradedOn().equals(DUE))
        .map(tx -> tuple(tx.getSymbol(), tx.getReason(), plain(tx.getShares())))
        .toList();
    }

    // 납부일에 낸 달러 · 2024년 세금 가운데 낸 원화
    private static void paidInFull(PortfolioEngine.Result result) {
      assertThat(result.transactions()).filteredOn(StrategyTransaction::isTaxPayment)
        .extracting(tx -> plain(tx.getTaxPaid())).containsExactly("236.92");
      assertThat(plain(result.taxPayments().paidKrw().get(2024))).isEqualTo("308000");
    }

    @Test
    @DisplayName("판매 방식을 비우면 납부일에 현금이 없어 팔지 않고 양도세를 남긴다")
    void none() {
      PortfolioEngine.Result result = run(null, "20", "2");

      assertThat(dueTrades(result)).isEmpty();
      assertThat(result.taxPayments().paidKrw()).isEmpty();
    }

    @Test
    @DisplayName("납부일이 배당락일이면 양도세를 먼저 내고(모자라면 판매 방식대로 팔고) 배당은 그날 아침 보유 수로 받는다")
    void taxBeforeDividendOnDueDate() {
      dividends("AAA", dividend("AAA", DUE, "3"));

      PortfolioEngine.Result unsold = run(null, "20", "2");
      PortfolioEngine.Result sold = run(PortfolioTaxSale.CUSTOM_ORDER, "20", "2", 2, 1, 3);

      assertThat(dueTrades(unsold)).isEmpty();
      assertThat(unsold.taxPayments().paidKrw()).isEmpty();
      assertThat(unsold.dividends()).extracting(paid -> tuple(paid.exDate(), plain(paid.amountUsd())))
        .containsExactly(tuple(DUE, "300"));
      assertThat(plain(unsold.cashUsd())).isEqualTo("300");
      assertThat(dueTrades(sold)).containsExactly(tuple("BBB", TradeReason.TAX_SALE, "-100"),
        tuple("AAA", TradeReason.TAX_SALE, "-1.846"), tuple(null, TradeReason.TAX_PAYMENT, "0"));
      paidInFull(sold);
      // AAA 는 납부용으로 판 1.846주까지 아침 보유 100주로 배당
      assertThat(sold.dividends()).extracting(paid -> plain(paid.amountUsd())).containsExactly("300");
    }

    @Test
    @DisplayName("정한 순서 방식은 순서가 작은 줄부터 납부일 종가에 팔고 앞 줄을 다 팔아도 모자라면 다음 줄을 팔아 낸다")
    void customOrder() {
      // BBB 100주 200 달러, 남은 36.92 달러 ÷ AAA 20 달러
      PortfolioEngine.Result result = run(PortfolioTaxSale.CUSTOM_ORDER, "20", "2", 2, 1, 3);

      assertThat(dueTrades(result)).containsExactly(tuple("BBB", TradeReason.TAX_SALE, "-100"),
        tuple("AAA", TradeReason.TAX_SALE, "-1.846"), tuple(null, TradeReason.TAX_PAYMENT, "0"));
      assertThat(result.transactions()).filteredOn(tx -> tx.getReason() == TradeReason.TAX_SALE)
        .extracting(StrategyTransaction::getTrigger).containsOnly("양도세 납부용 매도");
      paidInFull(result);
    }

    @Test
    @DisplayName("모든 줄을 다 팔아도 모자라면 판 만큼 내고 남은 양도세를 남긴다")
    void sellsEverythingWhenShort() {
      // AAA 50 · BBB 50 · SIG 50 달러, SIG 는 납부일 데드 크로스지만 먼저 다 팔림
      PortfolioEngine.Result result = engine.run(scenario(PortfolioTaxSale.CUSTOM_ORDER, "0.5", "0.5", "1", 1, 2, 3)
        .build());

      assertThat(dueTrades(result)).containsExactly(tuple("AAA", TradeReason.TAX_SALE, "-100"),
        tuple("BBB", TradeReason.TAX_SALE, "-100"), tuple("SIG", TradeReason.TAX_SALE, "-50"),
        tuple(null, TradeReason.TAX_PAYMENT, "0"));
      // 150 달러 × 1300원
      assertThat(plain(result.taxPayments().paidKrw().get(2024))).isEqualTo("195000");
      assertThat(plain(result.cashUsd())).isEqualTo("0");
    }

    @Test
    @DisplayName("납부일 일봉이 없는 줄은 팔지 않고 다음 줄을 판다")
    void skipsLineWithoutCandle() {
      PortfolioEngine.Result result = run(PortfolioTaxSale.CUSTOM_ORDER, "20", null, 2, 1, 3);

      // 236.92 달러 ÷ AAA 20 달러
      assertThat(dueTrades(result)).containsExactly(tuple("AAA", TradeReason.TAX_SALE, "-11.846"),
        tuple(null, TradeReason.TAX_PAYMENT, "0"));
      paidInFull(result);
    }

    @Test
    @DisplayName("손실 종목부터 방식은 평가 손익이 작은 줄부터 판다")
    void lossFirst() {
      // BBB(-104만원) 100주 200 달러, SIG(0) 36.92 달러 ÷ 80 달러, AAA(+130만원)는 팔지 않음
      PortfolioEngine.Result result = run(PortfolioTaxSale.LOSS_FIRST, "20", "2");

      assertThat(dueTrades(result)).containsExactly(tuple("BBB", TradeReason.TAX_SALE, "-100"),
        tuple("SIG", TradeReason.TAX_SALE, "-0.4615"), tuple(null, TradeReason.TAX_PAYMENT, "0"));
      paidInFull(result);
      assertThat(result.positions()).extracting(position -> plain(position.shares()))
        .containsExactly("100", "0", "49.5385");
    }

    @Test
    @DisplayName("수수료가 있으면 수수료를 뺀 판 돈으로 평가 손익 · 팔 양을 셈하고 수수료 센트 반올림에도 모자라지 않게 판다")
    void lossFirstWithFee() {
      // 1% 수수료: BBB 99주 · SIG 48.515주, 양도세 28만 5,234원 ÷ 1300 = 219.41 달러
      // BBB(-104만 5,174원) 99주의 판 돈 196.02 달러, SIG(-10만 1,415.6원)는 남은 23.39 달러 + 1센트 ÷ (80 × 0.99)
      PortfolioEngine.Result result = engine.run(scenario(PortfolioTaxSale.LOSS_FIRST, "20", "2", "80")
        .tradingFeeRate(new BigDecimal("0.01")).build());

      assertThat(dueTrades(result)).containsExactly(tuple("BBB", TradeReason.TAX_SALE, "-99"),
        tuple("SIG", TradeReason.TAX_SALE, "-0.29545455"), tuple(null, TradeReason.TAX_PAYMENT, "0"));
      assertThat(result.transactions()).filteredOn(tx -> tx.getReason() == TradeReason.TAX_SALE)
        .extracting(tx -> plain(tx.getProceeds())).containsExactly("196.02", "23.396364");
      assertThat(result.transactions()).filteredOn(StrategyTransaction::isTaxPayment)
        .extracting(tx -> plain(tx.getTaxPaid())).containsExactly("219.41");
      assertThat(plain(result.taxPayments().paidKrw().get(2024))).isEqualTo("285234");
    }

    @Test
    @DisplayName("슬리피지가 있어도 싸진 체결가로 셈한 만큼 팔아 양도세를 다 낸다")
    void lossFirstWithSlippage() {
      PortfolioEngine.Result result = engine.run(scenario(PortfolioTaxSale.LOSS_FIRST, "20", "2", "80")
        .slippageRate(new BigDecimal("0.01")).build());

      List<StrategyTransaction> taxSales = result.transactions().stream()
        .filter(tx -> tx.getReason() == TradeReason.TAX_SALE).toList();
      assertThat(taxSales).extracting(StrategyTransaction::getSymbol, tx -> plain(tx.getPrice()))
        .containsExactly(tuple("BBB", "1.98"), tuple("SIG", "79.2"));
      BigDecimal proceeds = taxSales.stream().map(StrategyTransaction::getProceeds).reduce(BigDecimal.ZERO, BigDecimal::add);
      assertThat(result.transactions()).filteredOn(StrategyTransaction::isTaxPayment).singleElement()
        .satisfies(payment -> assertThat(proceeds.subtract(payment.getTaxPaid()))
          .isBetween(BigDecimal.ZERO, new BigDecimal("0.01")));
    }

    @Test
    @DisplayName("목표 비중 방식은 목표(줄 금액 비중 × 주식 평가 합)보다 넘친 줄부터 넘친 만큼 판다")
    void targetWeightOverweightFirst() {
      // 평가 AAA 4100 · BBB 200 · SIG 4000 달러, 목표 2766.67 달러씩이라 가장 넘친 AAA 에서 236.92 달러 ÷ 41 달러, SIG 는 팔지 않음
      PortfolioEngine.Result result = run(PortfolioTaxSale.TARGET_WEIGHT, "41", "2");

      assertThat(dueTrades(result)).containsExactly(tuple("AAA", TradeReason.TAX_SALE, "-5.77853659"),
        tuple(null, TradeReason.TAX_PAYMENT, "0"));
      paidInFull(result);
    }

    @Test
    @DisplayName("목표 비중 방식은 넘친 만큼을 다 팔아도 모자라면 남은 몫을 목표 비중대로 나눠 줄마다 한 번씩 판다")
    void targetWeightSpreadsRest() {
      // 평가 AAA 4000 · BBB 4030 · SIG 4000 달러, 목표 4010 달러씩이라 BBB 넘친 20 달러, 남은 216.92 달러를 셋으로 72.30666667 달러씩
      PortfolioEngine.Result result = run(PortfolioTaxSale.TARGET_WEIGHT, "40", "40.3");

      assertThat(dueTrades(result)).containsExactly(tuple("AAA", TradeReason.TAX_SALE, "-1.80766667"),
        tuple("BBB", TradeReason.TAX_SALE, "-2.29048801"), tuple("SIG", TradeReason.TAX_SALE, "-0.90383334"),
        tuple(null, TradeReason.TAX_PAYMENT, "0"));
      paidInFull(result);
    }

    @Test
    @DisplayName("목표 비중 방식에서 나눈 몫이 남은 판 돈보다 큰 줄은 다 팔고 남은 몫을 나머지 줄에 다시 나눈다")
    void targetWeightRefillsCappedLine() {
      // 평가 AAA 100 · BBB 50 · SIG 100 달러, 목표 83.33 달러씩, AAA · SIG 넘친 16.67 달러씩 뒤 남은 203.59 달러의 셋 몫 67.86 달러가 BBB 50 달러보다 큼
      // BBB 는 다 팔고 남은 153.59 달러를 AAA · SIG 가 76.79 달러씩, SIG 는 납부일 데드 크로스로 남은 주식을 팖
      PortfolioEngine.Result result = engine.run(scenario(PortfolioTaxSale.TARGET_WEIGHT, "1", "0.5", "2").build());

      assertThat(dueTrades(result)).containsExactly(tuple("AAA", TradeReason.TAX_SALE, "-93.46"),
        tuple("BBB", TradeReason.TAX_SALE, "-100"), tuple("SIG", TradeReason.TAX_SALE, "-46.73"),
        tuple(null, TradeReason.TAX_PAYMENT, "0"), tuple("SIG", TradeReason.STRATEGY_SELL, "-3.27"));
      paidInFull(result);
    }

    @Test
    @DisplayName("이익 · 손실 섞기 방식은 손실 줄 · 이익 줄 묶음을 달러당 평가 손익으로 나눠 판 이익 합이 0 이 되게 판다")
    void gainNeutral() {
      // 손실 묶음 BBB(-104만원 · 200 달러), 이익 묶음 AAA(+130만원 · 2000 달러) · SIG(0 · 4000 달러)
      PortfolioEngine.Result result = run(PortfolioTaxSale.GAIN_NEUTRAL, "20", "2");

      assertThat(dueTrades(result)).extracting(trade -> trade.toList().subList(0, 2)).containsExactly(
        List.of("AAA", TradeReason.TAX_SALE), List.of("BBB", TradeReason.TAX_SALE), List.of("SIG", TradeReason.TAX_SALE),
        Arrays.asList(null, TradeReason.TAX_PAYMENT));
      paidInFull(result);
      BigDecimal realized2025 = CapitalGainsTaxCalculator.realizedByYear(
        CapitalGainsTaxCalculator.realizedGains(result.transactions())).get(2025);
      assertThat(realized2025.abs()).isLessThan(BigDecimal.ONE);
    }

    @Test
    @DisplayName("12월 31일에 판 이익은 결제된 다음 해 몫이라 그다음 해 5월 납부일에 내지 않는다")
    void taxForSettlementYear() {
      // AAA 시작일 10 달러에 100주, 12월 31일 100 달러에 익절해 1170만원 이익
      LocalDate december31 = LocalDate.of(2024, 12, 31);
      prices("AAA", candle("AAA", START, "10"), candle("AAA", december31, "100"), candle("AAA", DUE, "100"));
      PortfolioRequest request = request(DUE, selling("AAA", "1300000", "9", null)).capitalGainsTax(true).build();

      PortfolioEngine.Result result = engine.run(request);

      assertThat(result.transactions()).noneMatch(StrategyTransaction::isTaxPayment);
      assertThat(PortfolioCalculator.of(request, result).capitalGainsTax().years())
        .extracting(CapitalGainsTax.Year::year, CapitalGainsTax.Year::dueDate).containsExactly(tuple(2025, null));
    }

    @Test
    @DisplayName("이익 · 손실 섞기 방식은 이익 줄이 없으면 손실 종목부터와 같은 차례로 판다")
    void gainNeutralWithoutGains() {
      // BBB(-104만원) 100주 200 달러, SIG(-65만원) 36.92 달러 ÷ 70 달러, AAA(-52만원)는 팔지 않음
      PortfolioEngine.Result result = engine.run(scenario(PortfolioTaxSale.GAIN_NEUTRAL, "6", "2", "70").build());

      assertThat(dueTrades(result)).containsExactly(tuple("BBB", TradeReason.TAX_SALE, "-100"),
        tuple("SIG", TradeReason.TAX_SALE, "-0.52742858"), tuple(null, TradeReason.TAX_PAYMENT, "0"));
      paidInFull(result);
    }

    @Test
    @DisplayName("이익 · 손실 섞기 방식은 손실 줄이 없으면 손실 종목부터와 같은 차례로 판다")
    void gainNeutralWithoutLosses() {
      // SIG(0) 236.92 달러 ÷ 80 달러, BBB(+65만원) · AAA(+130만원)는 팔지 않음
      PortfolioEngine.Result result = run(PortfolioTaxSale.GAIN_NEUTRAL, "20", "15");

      assertThat(dueTrades(result)).containsExactly(tuple("SIG", TradeReason.TAX_SALE, "-2.9615"),
        tuple(null, TradeReason.TAX_PAYMENT, "0"));
      paidInFull(result);
    }

    // SIG 를 1,300만원으로 800주 · 3,900만원 이익이라 양도세 803만원 ÷ 1300 = 6,176.92 달러, 3월 10일 판 돈 전부로 500주
    private PortfolioEngine.Result bigTax(String aaa, String bbb, String sig) {
      return engine.run(scenario(PortfolioTaxSale.GAIN_NEUTRAL, aaa, bbb, sig)
        .assets(List.of(ordered("AAA", null, null), ordered("BBB", null, null),
          new PortfolioAsset("SIG", new BigDecimal("13000000"), null, null, null, cross(2, 3), null)))
        .build());
    }

    // 납부일에 낸 6,176.92 달러 · 2024년 세금 803만원
    private static void paidBigTax(PortfolioEngine.Result result) {
      assertThat(result.transactions()).filteredOn(StrategyTransaction::isTaxPayment)
        .extracting(tx -> plain(tx.getTaxPaid())).containsExactly("6176.92");
      assertThat(plain(result.taxPayments().paidKrw().get(2024))).isEqualTo("8030000");
    }

    @Test
    @DisplayName("이익 · 손실 섞기 방식에서 손실 줄 몫이 손실 줄의 판 돈보다 크면 손실 줄은 다 팔고 남은 몫을 이익 줄에서 판다")
    void gainNeutralLosersShort() {
      // 손실 BBB(-13만원 · 900 달러)를 다 팔고 남은 5,276.92 달러를 이익 묶음 AAA(+130만원 · 2000 달러) · SIG(0 · 40000 달러)가 가치대로
      PortfolioEngine.Result result = bigTax("20", "9", "80");

      assertThat(dueTrades(result)).containsExactly(tuple("AAA", TradeReason.TAX_SALE, "-12.56409524"),
        tuple("BBB", TradeReason.TAX_SALE, "-100"), tuple("SIG", TradeReason.TAX_SALE, "-62.8204762"),
        tuple(null, TradeReason.TAX_PAYMENT, "0"));
      paidBigTax(result);
    }

    @Test
    @DisplayName("이익 · 손실 섞기 방식에서 이익 줄 몫이 이익 줄의 판 돈보다 크면 이익 줄은 다 팔고 남은 몫을 손실 줄에서 판다")
    void gainNeutralWinnersShort() {
      // 이익 AAA(+130만원 · 2000 달러)를 다 팔고 남은 4,176.92 달러를 손실 묶음 BBB(-104만원 · 200 달러) · SIG(-1,300만원 · 30000 달러)가 가치대로
      PortfolioEngine.Result result = bigTax("20", "2", "60");

      assertThat(dueTrades(result)).containsExactly(tuple("AAA", TradeReason.TAX_SALE, "-100"),
        tuple("BBB", TradeReason.TAX_SALE, "-13.83086093"), tuple("SIG", TradeReason.TAX_SALE, "-69.15430464"),
        tuple(null, TradeReason.TAX_PAYMENT, "0"));
      paidBigTax(result);
    }
  }

  @Nested
  @DisplayName("익절 · 손절")
  class SellRules {

    @Test
    @DisplayName("줄마다 평균 단가 대비 익절 · 손절 기준가에 닿은 날 기준가에 전량 팔고 판 돈은 공용 현금에 두며 산 날 · 일봉이 없는 날은 보지 않는다")
    void sellsEachLineAtItsTrigger() {
      prices("AAA", bar("AAA", day(0), "10", "12", "10", "10"), bar("AAA", day(1), "10.5", "11.2", "10.4", "11"),
        candle("AAA", day(2), "12"));
      prices("BBB", candle("BBB", day(0), "10"), bar("BBB", day(2), "9", "9", "7.5", "8"));

      PortfolioEngine.Result result = engine.run(request(day(2), selling("AAA", "1300000", "0.1", null),
        selling("BBB", "1300000", null, "0.2")).periodEnd(PeriodEnd.SELL_AT_END).build());

      assertThat(trades(result)).containsExactly(
        tuple("AAA", TradeReason.BUY, day(0), "한 번에 매수", "10", "100", "1300000"),
        tuple("BBB", TradeReason.BUY, day(0), "한 번에 매수", "10", "100", "1300000"),
        tuple("AAA", TradeReason.TAKE_PROFIT, day(1), "10.0%익절", "11", "-100", "0"),
        tuple("BBB", TradeReason.STOP_LOSS, day(2), "20.0%손절", "8", "-100", "0"));
      assertThat(result.transactions()).extracting(tx -> tuple(plain(tx.getProceeds()), plain(tx.getRealizedProfit())))
        .containsExactly(tuple(null, null), tuple(null, null), tuple("1100", "100"), tuple("800", "-200"));
      assertThat(daily(result)).containsExactly(
        tuple(day(0), "2000", "2600000"), tuple(day(1), "2100", "2730000"), tuple(day(2), "1900", "2470000"));
      assertThat(positions(result)).containsExactly(
        tuple("AAA", "1300000", "0", "12", "0"), tuple("BBB", "1300000", "0", "8", "0"));
      assertThat(plain(result.cashUsd())).isEqualTo("1900");
      assertThat(plain(result.totalAssetKrw())).isEqualTo("2470000");
    }

    @Test
    @DisplayName("판 돈은 공용 현금이라 판 날부터 회차 매수가 먼저 쓰고 판 종목도 회차에 다시 산다")
    void proceedsFundRounds() {
      prices("AAA", candle("AAA", START, "10"), bar("AAA", APR, "10.5", "11.5", "10", "10"), candle("AAA", MAY, "10"));
      monthly("BBB", "10", "10", "10");

      PortfolioEngine.Result result = engine.run(request(MAY, selling("AAA", "1300000", "0.1", null),
        asset("BBB", "1300000")).method(PortfolioMethod.DCA).build());

      assertThat(trades(result)).containsExactly(
        tuple("AAA", TradeReason.DCA_BUY, START, "월정액", "10", "100", "1300000"),
        tuple("BBB", TradeReason.DCA_BUY, START, "월정액", "10", "100", "1300000"),
        tuple("AAA", TradeReason.TAKE_PROFIT, APR, "10.0%익절", "11", "-100", "0"),
        tuple("AAA", TradeReason.DCA_BUY, APR, "월정액", "10", "100", "0"),
        tuple("BBB", TradeReason.DCA_BUY, APR, "월정액", "10", "100", "1170000"),
        tuple("AAA", TradeReason.DCA_BUY, MAY, "월정액", "10", "100", "1300000"),
        tuple("BBB", TradeReason.DCA_BUY, MAY, "월정액", "10", "100", "1300000"));
      // 판 돈 1100 달러 가운데 AAA 회차가 1000 달러, BBB 회차가 남은 100 달러
      assertThat(result.transactions()).extracting(tx -> plain(tx.getCashUsed()))
        .containsExactly(null, null, null, "1000", "100", null, null);
      assertThat(plain(result.totalInvestedKrw())).isEqualTo("6370000");
      assertThat(result.positions()).extracting(position -> plain(position.shares())).containsExactly("200", "300");
    }

    @Test
    @DisplayName("평균 단가는 매수 수수료를 넣은 원가로 보고 판 돈에서 매도 수수료를 뺀다")
    void fees() {
      prices("AAA", candle("AAA", START, "10"), bar("AAA", day(1), "12", "12", "11.9", "12"));

      PortfolioEngine.Result result = engine.run(request(day(1), selling("AAA", "1300000", "0.1", null))
        .tradingFeeRate(new BigDecimal("0.01")).build());

      // 원가 1000 달러 ÷ 99주 대비 시가 12 달러, 1188 달러에서 수수료 11.88 달러
      StrategyTransaction sale = result.transactions().get(1);
      assertThat(tuple(sale.getReason(), sale.getTrigger(), plain(sale.getShares()), plain(sale.getFee()),
        plain(sale.getProceeds()), plain(sale.getRealizedProfit())))
        .isEqualTo(tuple(TradeReason.TAKE_PROFIT, "18.8%익절", "-99", "11.88", "1176.12", "176.12"));
      assertThat(plain(result.cashUsd())).isEqualTo("1176.12");
    }

    @Test
    @DisplayName("판 종목은 다음 리밸런싱이 판 돈으로 처음 비중까지 다시 산다")
    void rebalanceBuysBack() {
      LocalDate april1 = LocalDate.of(2024, 4, 1);
      prices("AAA", candle("AAA", START, "10"), bar("AAA", day(1), "10.5", "11.5", "10.4", "11"),
        candle("AAA", april1, "10.5"));
      prices("BBB", candle("BBB", START, "10"), candle("BBB", april1, "10"));

      PortfolioEngine.Result result = engine.run(request(april1, selling("AAA", "1300000", "0.1", null),
        asset("BBB", "1300000")).rebalance(PortfolioRebalance.MONTHLY).build());

      // 4월 1일 BBB 1000 + 현금 1100 달러의 반 1050 달러씩
      assertThat(trades(result)).containsExactly(
        tuple("AAA", TradeReason.BUY, START, "한 번에 매수", "10", "100", "1300000"),
        tuple("BBB", TradeReason.BUY, START, "한 번에 매수", "10", "100", "1300000"),
        tuple("AAA", TradeReason.TAKE_PROFIT, day(1), "10.0%익절", "11", "-100", "0"),
        tuple("AAA", TradeReason.REBALANCE_BUY, april1, "리밸런싱 매수", "10.5", "100", "0"),
        tuple("BBB", TradeReason.REBALANCE_BUY, april1, "리밸런싱 매수", "10", "5", "0"));
      assertThat(plain(result.cashUsd())).isEqualTo("0");
      assertThat(plain(result.totalAssetKrw())).isEqualTo("2730000");
    }
  }

  @Nested
  @DisplayName("연말 정리")
  class YearEndHarvests {

    private final LocalDate december27 = LocalDate.of(2024, 12, 27);
    private final LocalDate december31 = LocalDate.of(2024, 12, 31);

    // 종목 · 이유 · 거래일 · 주식 수
    private List<Tuple> harvested(PortfolioEngine.Result result) {
      return result.transactions().stream().filter(StrategyTransaction::isYearEndHarvest)
        .map(tx -> tuple(tx.getSymbol(), tx.getReason(), tx.tradedOn(), plain(tx.getShares())))
        .toList();
    }

    @Test
    @DisplayName("공제를 채울 때는 결제가 같은 해 안에 끝나는 마지막 거래일에 평가 이익 큰 종목부터 팔고 같은 값에 다시 사며 연말 정리 날 일봉이 없는 종목은 건너뛴다")
    void fillsFromBiggestGain() {
      // AAA 130만원 · BBB 195만원 이익, CCC 는 12월 31일 일봉뿐(520만원 이익)
      prices("AAA", candle("AAA", START, "10"), candle("AAA", december27, "20"), candle("AAA", december31, "20"));
      prices("BBB", candle("BBB", START, "10"), candle("BBB", december27, "25"), candle("BBB", december31, "25"));
      prices("CCC", candle("CCC", START, "10"), candle("CCC", december31, "50"));

      PortfolioEngine.Result result = engine.run(request(december31, asset("AAA", "1300000"),
        asset("BBB", "1300000"), asset("CCC", "1300000")).capitalGainsTax(true).yearEndHarvest(true).build());

      // BBB 100주 전부(195만원) 뒤 남은 55만원 ÷ AAA 주당 1만 3,000원
      assertThat(harvested(result)).containsExactly(
        tuple("BBB", TradeReason.HARVEST_GAIN_SELL, december27, "-100"),
        tuple("BBB", TradeReason.HARVEST_GAIN_BUY, december27, "100"),
        tuple("AAA", TradeReason.HARVEST_GAIN_SELL, december27, "-42.3076923"),
        tuple("AAA", TradeReason.HARVEST_GAIN_BUY, december27, "42.3076923"));
      assertThat(result.positions()).extracting(position -> plain(position.shares())).containsExactly("100", "100", "100");
      assertThat(plain(result.cashUsd())).isEqualTo("0");
    }

    @Test
    @DisplayName("기간 끝에 팔면 연말 정리 날에 기간 끝 매도하는 종목은 연말 정리하지 않는다")
    void skipsLinesSoldAtEnd() {
      // AAA 는 12월 27일이 마지막 일봉이라 12월 27일에 기간 끝 매도
      prices("AAA", candle("AAA", START, "10"), candle("AAA", december27, "20"));
      prices("BBB", candle("BBB", START, "10"), candle("BBB", december27, "25"), candle("BBB", december31, "25"));

      PortfolioEngine.Result result = engine.run(request(december31, asset("AAA", "1300000"), asset("BBB", "1300000"))
        .capitalGainsTax(true).yearEndHarvest(true).periodEnd(PeriodEnd.SELL_AT_END).build());

      assertThat(harvested(result)).containsExactly(
        tuple("BBB", TradeReason.HARVEST_GAIN_SELL, december27, "-100"),
        tuple("BBB", TradeReason.HARVEST_GAIN_BUY, december27, "100"));
      assertThat(result.transactions()).filteredOn(tx -> tx.getReason() == TradeReason.PERIOD_END_SALE).hasSize(2);
    }

    @Test
    @DisplayName("손실을 상계할 때는 평가 손실 큰 종목부터 팔고, 연말 정리를 끄면 팔지 않는다")
    void offsetsFromBiggestLoss() {
      // DDD 익절로 650만원 이익, AAA 65만원 · BBB 208만원 손실
      prices("AAA", candle("AAA", START, "10"), candle("AAA", december27, "5"), candle("AAA", december31, "5"));
      prices("BBB", candle("BBB", START, "10"), candle("BBB", december27, "2"), candle("BBB", december31, "2"));
      prices("DDD", candle("DDD", START, "10"), bar("DDD", day(1), "10", "25", "10", "20"));
      PortfolioRequest.PortfolioRequestBuilder request = request(december31, asset("AAA", "1300000"),
        asset("BBB", "2600000"), selling("DDD", "6500000", "1", null)).capitalGainsTax(true);

      PortfolioEngine.Result result = engine.run(request.yearEndHarvest(true).build());

      assertThat(harvested(result)).containsExactly(
        tuple("BBB", TradeReason.HARVEST_LOSS_SELL, december27, "-200"),
        tuple("BBB", TradeReason.HARVEST_LOSS_BUY, december27, "200"),
        tuple("AAA", TradeReason.HARVEST_LOSS_SELL, december27, "-100"),
        tuple("AAA", TradeReason.HARVEST_LOSS_BUY, december27, "100"));
      assertThat(harvested(engine.run(request.yearEndHarvest(false).build()))).isEmpty();
    }
  }
}
