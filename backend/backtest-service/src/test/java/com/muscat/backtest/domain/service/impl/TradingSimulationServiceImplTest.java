package com.muscat.backtest.domain.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.never;
import static org.mockito.BDDMockito.verify;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verifyNoInteractions;

import com.muscat.backtest.common.enums.response.BacktestResponse;
import com.muscat.backtest.common.enums.type.BacktestType;
import com.muscat.backtest.common.enums.type.PeriodEnd;
import com.muscat.backtest.common.exception.BacktestException;
import com.muscat.backtest.common.logging.BacktestLogger;
import com.muscat.backtest.domain.dto.market.DividendDto;
import com.muscat.backtest.domain.dto.market.FxRateDto;
import com.muscat.backtest.domain.dto.request.SimulationRequest;
import com.muscat.backtest.domain.dto.response.CapitalGainsTax;
import com.muscat.backtest.domain.dto.response.DailyValue;
import com.muscat.backtest.domain.dto.response.PurchaseDayReturn;
import com.muscat.backtest.domain.dto.response.SimulationResponse;
import com.muscat.backtest.domain.dto.response.YearEndComparison;
import com.muscat.backtest.domain.mapper.ResponseMapper;
import com.muscat.backtest.domain.model.OptimalTiming;
import com.muscat.backtest.domain.model.SimulationCalculationResult;
import com.muscat.backtest.domain.port.MarketDataPort;
import com.muscat.backtest.domain.service.support.BacktestHistoryRecorder;
import com.muscat.commonlib.dto.OHLCPriceDto;
import com.muscat.commonlib.dto.StockPriceDto;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.slf4j.MDC;

@ExtendWith(MockitoExtension.class)
@DisplayName("TradingSimulationService 단위 테스트")
class TradingSimulationServiceImplTest {

  @Mock
  private MarketDataPort marketDataPort;

  @Mock
  private ResponseMapper responseMapper;

  @Mock
  private BacktestHistoryRecorder backtestHistoryRecorder;

  private TradingSimulationServiceImpl tradingSimulationService;

  private static final String TEST_USER_ID = "test-user@example.com";
  private static final String TEST_SYMBOL = "AAPL";

  private SimulationRequest testSimulationRequest;

  @BeforeEach
  void setUp() {
    tradingSimulationService = new TradingSimulationServiceImpl(marketDataPort, responseMapper, backtestHistoryRecorder,
      Clock.systemDefaultZone());
    testSimulationRequest = SimulationRequest.builder().dividendTaxRate(BigDecimal.ZERO)
      .symbol(TEST_SYMBOL)
      .purchaseDate(LocalDate.of(2024, 1, 15))
      .investmentAmount(new BigDecimal("1000000"))
      .tradingFeeRate(new BigDecimal("0.0025"))
      .userId(TEST_USER_ID)
      .reinvestDividends(false)
      .dividendTaxRate(BigDecimal.ZERO)
      .build();
    lenient().when(marketDataPort.defaultFxRate()).thenReturn(new BigDecimal("1350"));
    // 기간 환율은 요청한 날마다 1350
    lenient().when(marketDataPort.getBulkFxRates(anyList())).thenAnswer(invocation -> {
      List<String> dates = invocation.getArgument(0);
      return dates.stream().distinct().collect(Collectors.toMap(date -> date, date -> new BigDecimal("1350")));
    });
  }

  @Nested
  @DisplayName("시뮬레이션 실행 테스트")
  class RunSimulationTests {

    @Test
    @DisplayName("산 날 환율이 없어 기본 환율로 계산하면 그 날을 응답에 싣고, 받은 평가일 환율은 넣지 않는다")
    void runSimulation_DefaultPurchaseFx_ListsDate() {
      OHLCPriceDto purchasePrice = createOHLCPrice(TEST_SYMBOL,
        testSimulationRequest.getPurchaseDate(), new BigDecimal("180.00"), true);
      given(marketDataPort.getFxRate(anyString()))
        .willReturn(new FxRateDto(testSimulationRequest.getPurchaseDate(), new BigDecimal("1350"), true));
      given(marketDataPort.getCurrentPrice(TEST_SYMBOL))
        .willReturn(createCurrentPrice(TEST_SYMBOL, new BigDecimal("230.00")));
      given(marketDataPort.getLatestFxRate())
        .willReturn(new FxRateDto(LocalDate.now(), new BigDecimal("1320.00")));
      given(marketDataPort.getDividendHistory(eq(TEST_SYMBOL), anyString(), anyString()))
        .willReturn(Collections.emptyList());
      given(marketDataPort.getOHLCPriceRange(eq(TEST_SYMBOL), anyString(), anyString()))
        .willReturn(List.of(purchasePrice));
      given(responseMapper.toSimulationResponse(any(SimulationRequest.class), any(SimulationCalculationResult.class),
        any(OptimalTiming.class), any(LocalDate.class)))
        .willReturn(createSimulationResponse());

      SimulationResponse result = tradingSimulationService.runSimulation(testSimulationRequest);

      assertThat(result.getDefaultFxDates()).containsExactly(testSimulationRequest.getPurchaseDate());
      assertThat(result.getDividendUnavailableSymbols()).isEmpty();
    }

    @Test
    @DisplayName("산 날 · 평가일이 첫 저장 환율보다 일러 환율이 없으면 기본 환율로 계산하고 두 날을 응답에 싣는다")
    void runSimulation_NoFxBeforeFirstStored_UsesDefault() {
      SimulationRequest pastSale = testSimulationRequest.toBuilder().saleDate(LocalDate.of(2024, 3, 15)).build();
      OHLCPriceDto purchasePrice = createOHLCPrice(TEST_SYMBOL, pastSale.getPurchaseDate(), new BigDecimal("180.00"), true);
      OHLCPriceDto salePrice = createOHLCPrice(TEST_SYMBOL, pastSale.getSaleDate(), new BigDecimal("200.00"), true);
      given(marketDataPort.getFxRate(anyString())).willReturn(null);
      given(marketDataPort.getDividendHistory(eq(TEST_SYMBOL), anyString(), anyString()))
        .willReturn(Collections.emptyList());
      given(marketDataPort.getOHLCPriceRange(eq(TEST_SYMBOL), anyString(), anyString()))
        .willReturn(List.of(purchasePrice, salePrice));
      given(responseMapper.toSimulationResponse(any(SimulationRequest.class), any(SimulationCalculationResult.class),
        any(OptimalTiming.class), any(LocalDate.class)))
        .willReturn(createSimulationResponse());

      SimulationResponse result = tradingSimulationService.runSimulation(pastSale);

      assertThat(result.getDefaultFxDates()).containsExactly(pastSale.getPurchaseDate(), pastSale.getSaleDate());
    }

    @Test
    @DisplayName("배당 이력을 못 받으면 배당 0 으로 계산하고 배당 못 받은 종목에 요청 종목을 실음")
    void runSimulation_DividendsUnavailable_ListsSymbol() {
      OHLCPriceDto purchasePrice = createOHLCPrice(TEST_SYMBOL,
        testSimulationRequest.getPurchaseDate(), new BigDecimal("180.00"), true);
      given(marketDataPort.getFxRate(anyString()))
        .willReturn(new FxRateDto(testSimulationRequest.getPurchaseDate(), new BigDecimal("1300")));
      given(marketDataPort.getCurrentPrice(TEST_SYMBOL))
        .willReturn(createCurrentPrice(TEST_SYMBOL, new BigDecimal("230.00")));
      given(marketDataPort.getLatestFxRate())
        .willReturn(new FxRateDto(LocalDate.now(), new BigDecimal("1320.00")));
      given(marketDataPort.getDividendHistory(eq(TEST_SYMBOL), anyString(), anyString())).willReturn(null);
      given(marketDataPort.getOHLCPriceRange(eq(TEST_SYMBOL), anyString(), anyString()))
        .willReturn(List.of(purchasePrice));
      ArgumentCaptor<SimulationCalculationResult> calculation = ArgumentCaptor.forClass(SimulationCalculationResult.class);
      given(responseMapper.toSimulationResponse(any(SimulationRequest.class), calculation.capture(), any(OptimalTiming.class), any(LocalDate.class)))
        .willReturn(createSimulationResponse());

      SimulationResponse result = tradingSimulationService.runSimulation(testSimulationRequest);

      assertThat(calculation.getValue().totalDividends()).isEqualByComparingTo("0");
      assertThat(result.getDividendUnavailableSymbols()).containsExactly(TEST_SYMBOL);
    }

    @Test
    @DisplayName("지수를 사는 시뮬레이션은 시세를 받기 전에 INDEX_NOT_TRADABLE 이고 히스토리를 남기지 않는다")
    void runSimulation_Index_Rejected() {
      testSimulationRequest.setSymbol("^GSPC");

      assertThatThrownBy(() -> tradingSimulationService.runSimulation(testSimulationRequest))
        .isInstanceOf(BacktestException.class)
        .extracting("code")
        .isEqualTo(BacktestResponse.INDEX_NOT_TRADABLE);
      verify(marketDataPort, never()).getOHLCPriceRange(anyString(), anyString(), anyString());
      verify(backtestHistoryRecorder, never()).saveBacktestHistory(any(), any(), any(), any());
    }

    @Test
    @DisplayName("실패로 끝나도 사용자 · 작업 · 종목 로그 컨텍스트는 남지 않고 추적 ID 는 남는다")
    void runSimulation_Failure_ClearsLogContext() {
      testSimulationRequest.setSymbol("^GSPC");
      MDC.put("traceId", "trace-1");

      try {
        assertThatThrownBy(() -> tradingSimulationService.runSimulation(testSimulationRequest))
          .isInstanceOf(BacktestException.class);

        assertThat(MDC.get(BacktestLogger.USER_ID)).isNull();
        assertThat(MDC.get(BacktestLogger.OPERATION)).isNull();
        assertThat(MDC.get(BacktestLogger.SYMBOL)).isNull();
        assertThat(MDC.get("traceId")).isEqualTo("trace-1");
      } finally {
        MDC.clear();
      }
    }

    @Test
    @DisplayName("기본 runSimulation 메서드는 recordHistory=true로 위임한다")
    void runSimulation_DefaultMethod_DelegatesToOverloaded() {
      // given
      OHLCPriceDto purchasePrice = createOHLCPrice(TEST_SYMBOL,
        testSimulationRequest.getPurchaseDate(),
        new BigDecimal("180.00"), true);
      StockPriceDto currentPrice = createCurrentPrice(TEST_SYMBOL, new BigDecimal("230.00"));
      FxRateDto purchaseFxRate = new FxRateDto(
        testSimulationRequest.getPurchaseDate(), new BigDecimal("1300.00"));
      FxRateDto currentFxRate = new FxRateDto(
        LocalDate.now(), new BigDecimal("1320.00"));

      SimulationResponse expectedResponse = createSimulationResponse();

      given(marketDataPort.getFxRate(anyString()))
        .willReturn(purchaseFxRate);
      given(marketDataPort.getCurrentPrice(TEST_SYMBOL))
        .willReturn(currentPrice);
      given(marketDataPort.getLatestFxRate())
        .willReturn(currentFxRate);
      given(marketDataPort.getDividendHistory(eq(TEST_SYMBOL), anyString(), anyString()))
        .willReturn(Collections.emptyList());
      given(marketDataPort.getOHLCPriceRange(eq(TEST_SYMBOL), anyString(), anyString()))
        .willReturn(List.of(purchasePrice));
      given(responseMapper.toSimulationResponse(any(SimulationRequest.class), any(SimulationCalculationResult.class),
        any(OptimalTiming.class), any(LocalDate.class)))
        .willReturn(expectedResponse);

      // when
      SimulationResponse result = tradingSimulationService.runSimulation(testSimulationRequest);

      // then
      assertThat(result).isNotNull();
      verify(backtestHistoryRecorder).saveBacktestHistory(eq(TEST_USER_ID), eq(BacktestType.COMPARISON),
        eq(testSimulationRequest), any());
    }

    @Test
    @DisplayName("시뮬레이션이 성공적으로 실행되고 히스토리가 기록된다")
    void runSimulation_WithRecordHistory_Success() {
      // given
      OHLCPriceDto purchasePrice = createOHLCPrice(TEST_SYMBOL,
        testSimulationRequest.getPurchaseDate(),
        new BigDecimal("180.00"), true);
      StockPriceDto currentPrice = createCurrentPrice(TEST_SYMBOL, new BigDecimal("230.00"));
      FxRateDto purchaseFxRate = new FxRateDto(
        testSimulationRequest.getPurchaseDate(), new BigDecimal("1300.00"));
      FxRateDto currentFxRate = new FxRateDto(
        LocalDate.now(), new BigDecimal("1320.00"));

      SimulationResponse expectedResponse = createSimulationResponse();

      given(marketDataPort.getFxRate(anyString()))
        .willReturn(purchaseFxRate);
      given(marketDataPort.getCurrentPrice(TEST_SYMBOL))
        .willReturn(currentPrice);
      given(marketDataPort.getLatestFxRate())
        .willReturn(currentFxRate);
      given(marketDataPort.getDividendHistory(eq(TEST_SYMBOL), anyString(), anyString()))
        .willReturn(Collections.emptyList());
      given(marketDataPort.getOHLCPriceRange(eq(TEST_SYMBOL), anyString(), anyString()))
        .willReturn(List.of(purchasePrice));
      given(responseMapper.toSimulationResponse(any(SimulationRequest.class), any(SimulationCalculationResult.class),
        any(OptimalTiming.class), any(LocalDate.class)))
        .willReturn(expectedResponse);

      // when
      SimulationResponse result = tradingSimulationService.runSimulation(testSimulationRequest);

      // then
      assertThat(result).isNotNull();
      assertThat(result).isEqualTo(expectedResponse);
      verify(backtestHistoryRecorder).saveBacktestHistory(eq(TEST_USER_ID), eq(BacktestType.COMPARISON),
        eq(testSimulationRequest), any());
      verify(marketDataPort, never()).getOHLCPrice(any(), any());
      verify(marketDataPort).getCurrentPrice(TEST_SYMBOL);
    }

    @Test
    @DisplayName("배당 재투자 시 배당일 주가는 BULK(getOHLCPriceRange)로 조회해 N+1을 막는다")
    void runSimulation_DividendReinvest_UsesBulkPriceLookup() {
      // given: 배당 재투자 ON + 배당 2건
      SimulationRequest reinvestRequest = SimulationRequest.builder().dividendTaxRate(BigDecimal.ZERO)
        .symbol(TEST_SYMBOL)
        .purchaseDate(LocalDate.of(2024, 1, 15))
        .investmentAmount(new BigDecimal("1000000"))
        .tradingFeeRate(new BigDecimal("0.0025"))
        .userId(TEST_USER_ID)
        .reinvestDividends(true)
        .dividendTaxRate(BigDecimal.ZERO)
        .build();

      OHLCPriceDto purchasePrice = createOHLCPrice(TEST_SYMBOL,
        reinvestRequest.getPurchaseDate(), new BigDecimal("180.00"), true);
      OHLCPriceDto divDay1 = createOHLCPrice(TEST_SYMBOL, LocalDate.of(2024, 3, 15),
        new BigDecimal("200.00"), true);
      OHLCPriceDto divDay2 = createOHLCPrice(TEST_SYMBOL, LocalDate.of(2024, 6, 15),
        new BigDecimal("210.00"), true);

      given(marketDataPort.getFxRate(anyString()))
        .willReturn(new FxRateDto(reinvestRequest.getPurchaseDate(), new BigDecimal("1300.00")));
      given(marketDataPort.getCurrentPrice(TEST_SYMBOL))
        .willReturn(createCurrentPrice(TEST_SYMBOL, new BigDecimal("230.00")));
      given(marketDataPort.getLatestFxRate())
        .willReturn(new FxRateDto(LocalDate.now(), new BigDecimal("1320.00")));
      given(marketDataPort.getDividendHistory(eq(TEST_SYMBOL), anyString(), anyString()))
        .willReturn(List.of(
          new DividendDto(TEST_SYMBOL, LocalDate.of(2024, 3, 15), LocalDate.of(2024, 3, 20),
            null, new BigDecimal("0.50"), "USD", "test"),
          new DividendDto(TEST_SYMBOL, LocalDate.of(2024, 6, 15), LocalDate.of(2024, 6, 20),
            null, new BigDecimal("0.50"), "USD", "test")));
      // BULK: 배당일 주가 + 최적타이밍 모두 이 stub으로 (배당일 2건 포함)
      given(marketDataPort.getOHLCPriceRange(eq(TEST_SYMBOL), anyString(), anyString()))
        .willReturn(List.of(purchasePrice, divDay1, divDay2));
      given(responseMapper.toSimulationResponse(any(SimulationRequest.class), any(SimulationCalculationResult.class),
        any(OptimalTiming.class), any(LocalDate.class)))
        .willReturn(createSimulationResponse());

      // when
      SimulationResponse result = tradingSimulationService.runSimulation(reinvestRequest);

      // then: 매수가 · 배당일 주가 모두 기간 일봉에서 찾아 날짜별 시세 조회 없음
      assertThat(result).isNotNull();
      verify(marketDataPort, never()).getOHLCPrice(any(), any());
      verify(marketDataPort, atLeastOnce())
        .getOHLCPriceRange(eq(TEST_SYMBOL), anyString(), anyString());
    }

    @ParameterizedTest(name = "일봉 실패 {0}")
    @ValueSource(booleans = {true, false})
    @DisplayName("시세 서비스 장애로 기간 일봉이나 기간 환율을 못 받으면 날짜별 조회 없이 바로 MARKET_DATA_UNAVAILABLE")
    void marketDataDown(boolean candlesFail) {
      LocalDate purchase = LocalDate.of(2024, 1, 15);
      SimulationRequest request = SimulationRequest.builder()
        .symbol(TEST_SYMBOL).purchaseDate(purchase).investmentAmount(new BigDecimal("1000000")).build();
      BacktestException down = new BacktestException(BacktestResponse.MARKET_DATA_UNAVAILABLE);
      OHLCPriceDto candle = createOHLCPrice(TEST_SYMBOL, purchase, new BigDecimal("180.00"), true);
      lenient().when(marketDataPort.getFxRate(anyString())).thenReturn(new FxRateDto(purchase, new BigDecimal("1300.00")));
      lenient().when(marketDataPort.getLatestFxRate()).thenReturn(new FxRateDto(LocalDate.now(), new BigDecimal("1320.00")));
      lenient().when(marketDataPort.getCurrentPrice(TEST_SYMBOL)).thenReturn(createCurrentPrice(TEST_SYMBOL, new BigDecimal("230.00")));
      if (candlesFail) {
        given(marketDataPort.getOHLCPriceRange(eq(TEST_SYMBOL), anyString(), anyString())).willThrow(down);
      } else {
        given(marketDataPort.getOHLCPriceRange(eq(TEST_SYMBOL), anyString(), anyString())).willReturn(List.of(candle));
        given(marketDataPort.getBulkFxRates(any())).willThrow(down);
      }

      assertThatThrownBy(() -> tradingSimulationService.runSimulation(request, false))
        .isInstanceOf(BacktestException.class).extracting("code").isEqualTo(BacktestResponse.MARKET_DATA_UNAVAILABLE);
      verify(marketDataPort, never()).getOHLCPrice(any(), any());
    }

    @ParameterizedTest(name = "재투자 {0} · 연말 정리 {1} · 일봉 실패 {2}")
    @CsvSource({"true,false,true", "true,false,false", "false,true,true", "false,true,false"})
    @DisplayName("배당 재투자 · 연말 정리를 켰는데 기간 일봉이나 기간 환율을 못 받으면 MARKET_DATA_UNAVAILABLE")
    void periodDataFailure(boolean reinvest, boolean harvest, boolean candlesFail) {
      LocalDate purchase = LocalDate.of(2024, 1, 15);
      SimulationRequest request = SimulationRequest.builder().dividendTaxRate(BigDecimal.ZERO)
        .symbol(TEST_SYMBOL).purchaseDate(purchase).investmentAmount(new BigDecimal("1000000"))
        .reinvestDividends(reinvest).capitalGainsTax(harvest).yearEndHarvest(harvest).build();
      OHLCPriceDto candle = createOHLCPrice(TEST_SYMBOL, purchase, new BigDecimal("180.00"), true);
      lenient().when(marketDataPort.getOHLCPrice(any(), any())).thenReturn(candle);
      lenient().when(marketDataPort.getFxRate(anyString())).thenReturn(new FxRateDto(purchase, new BigDecimal("1300.00")));
      lenient().when(marketDataPort.getLatestFxRate()).thenReturn(new FxRateDto(LocalDate.now(), new BigDecimal("1320.00")));
      lenient().when(marketDataPort.getCurrentPrice(TEST_SYMBOL)).thenReturn(createCurrentPrice(TEST_SYMBOL, new BigDecimal("230.00")));
      if (candlesFail) {
        given(marketDataPort.getOHLCPriceRange(eq(TEST_SYMBOL), anyString(), anyString())).willThrow(new IllegalStateException("down"));
      } else {
        given(marketDataPort.getOHLCPriceRange(eq(TEST_SYMBOL), anyString(), anyString())).willReturn(List.of(candle));
        given(marketDataPort.getBulkFxRates(any())).willThrow(new IllegalStateException("down"));
      }

      assertThatThrownBy(() -> tradingSimulationService.runSimulation(request, false))
        .isInstanceOf(BacktestException.class).extracting("code").isEqualTo(BacktestResponse.MARKET_DATA_UNAVAILABLE);
    }

    @Test
    @DisplayName("recordHistory=false일 때 히스토리가 기록되지 않는다")
    void runSimulation_WithoutRecordHistory_NoHistorySaved() {
      // given
      OHLCPriceDto purchasePrice = createOHLCPrice(TEST_SYMBOL,
        testSimulationRequest.getPurchaseDate(),
        new BigDecimal("180.00"), true);
      StockPriceDto currentPrice = createCurrentPrice(TEST_SYMBOL, new BigDecimal("230.00"));
      FxRateDto purchaseFxRate = new FxRateDto(
        testSimulationRequest.getPurchaseDate(), new BigDecimal("1300.00"));
      FxRateDto currentFxRate = new FxRateDto(
        LocalDate.now(), new BigDecimal("1320.00"));

      SimulationResponse expectedResponse = createSimulationResponse();

      given(marketDataPort.getFxRate(anyString()))
        .willReturn(purchaseFxRate);
      given(marketDataPort.getCurrentPrice(TEST_SYMBOL))
        .willReturn(currentPrice);
      given(marketDataPort.getLatestFxRate())
        .willReturn(currentFxRate);
      given(marketDataPort.getDividendHistory(eq(TEST_SYMBOL), anyString(), anyString()))
        .willReturn(Collections.emptyList());
      given(marketDataPort.getOHLCPriceRange(eq(TEST_SYMBOL), anyString(), anyString()))
        .willReturn(List.of(purchasePrice));
      given(responseMapper.toSimulationResponse(any(SimulationRequest.class), any(SimulationCalculationResult.class),
        any(OptimalTiming.class), any(LocalDate.class)))
        .willReturn(expectedResponse);

      // when
      SimulationResponse result = tradingSimulationService.runSimulation(testSimulationRequest,
        false);

      // then
      assertThat(result).isNotNull();
      verify(backtestHistoryRecorder, never()).saveBacktestHistory(any(), any(), any(), any());
    }

    @Test
    @DisplayName("수동 환율을 사용한 시뮬레이션이 성공한다")
    void runSimulation_WithManualFxRates_Success() {
      // given
      BigDecimal manualPurchaseFxRate = new BigDecimal("1280.00");
      BigDecimal manualCurrentFxRate = new BigDecimal("1350.00");

      SimulationRequest requestWithManualFxRates = SimulationRequest.builder().dividendTaxRate(BigDecimal.ZERO)
        .symbol(TEST_SYMBOL)
        .purchaseDate(LocalDate.of(2024, 1, 15))
        .investmentAmount(new BigDecimal("1000000"))
        .userId(TEST_USER_ID)
        .purchaseFxRate(manualPurchaseFxRate)
        .currentFxRate(manualCurrentFxRate)
        .build();

      OHLCPriceDto purchasePrice = createOHLCPrice(TEST_SYMBOL,
        requestWithManualFxRates.getPurchaseDate(),
        new BigDecimal("180.00"), true);
      StockPriceDto currentPrice = createCurrentPrice(TEST_SYMBOL, new BigDecimal("230.00"));
      SimulationResponse expectedResponse = createSimulationResponse();

      given(marketDataPort.getCurrentPrice(TEST_SYMBOL))
        .willReturn(currentPrice);
      given(marketDataPort.getDividendHistory(eq(TEST_SYMBOL), anyString(), anyString()))
        .willReturn(Collections.emptyList());
      given(marketDataPort.getOHLCPriceRange(eq(TEST_SYMBOL), anyString(), anyString()))
        .willReturn(List.of(purchasePrice));
      given(responseMapper.toSimulationResponse(any(SimulationRequest.class), any(SimulationCalculationResult.class),
        any(OptimalTiming.class), any(LocalDate.class)))
        .willReturn(expectedResponse);

      // when
      SimulationResponse result = tradingSimulationService.runSimulation(requestWithManualFxRates);

      // then
      assertThat(result).isNotNull();
      // 수동 환율 설정 시 자동 환율 조회를 호출하지 않음
      verify(marketDataPort, never()).getFxRate(anyString());
      verify(marketDataPort, never()).getLatestFxRate();
    }

    @Test
    @DisplayName("userId가 null일 때 히스토리가 기록되지 않는다")
    void runSimulation_WithNullUserId_NoHistorySaved() {
      // given
      SimulationRequest requestWithoutUserId = SimulationRequest.builder().dividendTaxRate(BigDecimal.ZERO)
        .symbol(TEST_SYMBOL)
        .purchaseDate(LocalDate.of(2024, 1, 15))
        .investmentAmount(new BigDecimal("1000000"))
        .userId(null) // userId is null
        .build();

      OHLCPriceDto purchasePrice = createOHLCPrice(TEST_SYMBOL,
        requestWithoutUserId.getPurchaseDate(),
        new BigDecimal("180.00"), true);
      StockPriceDto currentPrice = createCurrentPrice(TEST_SYMBOL, new BigDecimal("230.00"));
      FxRateDto purchaseFxRate = new FxRateDto(
        requestWithoutUserId.getPurchaseDate(), new BigDecimal("1300.00"));
      FxRateDto currentFxRate = new FxRateDto(
        LocalDate.now(), new BigDecimal("1320.00"));

      SimulationResponse expectedResponse = createSimulationResponse();

      given(marketDataPort.getFxRate(anyString()))
        .willReturn(purchaseFxRate);
      given(marketDataPort.getCurrentPrice(TEST_SYMBOL))
        .willReturn(currentPrice);
      given(marketDataPort.getLatestFxRate())
        .willReturn(currentFxRate);
      given(marketDataPort.getDividendHistory(eq(TEST_SYMBOL), anyString(), anyString()))
        .willReturn(Collections.emptyList());
      given(marketDataPort.getOHLCPriceRange(eq(TEST_SYMBOL), anyString(), anyString()))
        .willReturn(List.of(purchasePrice));
      given(responseMapper.toSimulationResponse(any(SimulationRequest.class), any(SimulationCalculationResult.class),
        any(OptimalTiming.class), any(LocalDate.class)))
        .willReturn(expectedResponse);

      // when
      SimulationResponse result = tradingSimulationService.runSimulation(requestWithoutUserId);

      // then
      assertThat(result).isNotNull();
      // userId가 null이므로 히스토리 저장 안 함
      verify(backtestHistoryRecorder, never()).saveBacktestHistory(any(), any(), any(), any());
    }
  }

  @Nested
  @DisplayName("최적 타이밍 계산 테스트")
  class OptimalTimingTests {

    // responseMapper.toSimulationResponse 로 넘어가는 최적 타이밍 인자(매수일 · 매수가 · 매도일 · 매도가 · 수익률 순)
    private void runWith(List<OHLCPriceDto> range) {
      runWith(range, Map.of());
    }

    // 일자별 환율을 주지 않으면 모든 날이 1350
    private void runWith(List<OHLCPriceDto> range, Map<String, BigDecimal> fxRates) {
      // 매수는 가장 이른 날(응답 순서와 무관)
      OHLCPriceDto purchasePrice = range.stream().min(Comparator.comparing(OHLCPriceDto::date)).orElseThrow();
      if (!fxRates.isEmpty()) {
        given(marketDataPort.getBulkFxRates(anyList())).willReturn(fxRates);
      }

      given(marketDataPort.getOHLCPrice(eq(TEST_SYMBOL), anyString()))
        .willReturn(purchasePrice);
      if (testSimulationRequest.getPurchaseFxRate() == null) {
        given(marketDataPort.getFxRate(anyString()))
          .willReturn(new FxRateDto(testSimulationRequest.getPurchaseDate(), new BigDecimal("1300.00")));
      }
      given(marketDataPort.getCurrentPrice(TEST_SYMBOL))
        .willReturn(createCurrentPrice(TEST_SYMBOL, new BigDecimal("230.00")));
      if (testSimulationRequest.getCurrentFxRate() == null) {
        given(marketDataPort.getLatestFxRate())
          .willReturn(new FxRateDto(LocalDate.now(), new BigDecimal("1320.00")));
      }
      given(marketDataPort.getDividendHistory(eq(TEST_SYMBOL), anyString(), anyString()))
        .willReturn(Collections.emptyList());
      given(marketDataPort.getOHLCPriceRange(eq(TEST_SYMBOL), anyString(), anyString()))
        .willReturn(range);
      given(responseMapper.toSimulationResponse(any(SimulationRequest.class), any(SimulationCalculationResult.class),
        any(OptimalTiming.class), any(LocalDate.class)))
        .willReturn(createSimulationResponse());

      tradingSimulationService.runSimulation(testSimulationRequest, false);
    }

    private OHLCPriceDto candle(String date, String close) {
      return createOHLCPrice(TEST_SYMBOL, LocalDate.parse(date), new BigDecimal(close), true);
    }

    @Test
    @DisplayName("매도일이 매수일보다 앞서는 답을 내지 않는다")
    void optimalTiming_NeverSellsBeforeBuying() {
      // given: 고점(7/28)이 먼저, 최저(8/12)가 뒤 — 따로 뽑으면 8월 매수 · 7월 매도
      runWith(List.of(
        candle("2026-07-02", "308.36"),
        candle("2026-07-28", "339.79"),
        candle("2026-08-12", "302.25"),
        candle("2026-08-26", "312.84")
      ));


      ArgumentCaptor<OptimalTiming> timing = ArgumentCaptor.forClass(OptimalTiming.class);
      verify(responseMapper).toSimulationResponse(any(SimulationRequest.class), any(SimulationCalculationResult.class),
        timing.capture(), any(LocalDate.class));

      // then: 7/2 에 사서 7/28 에 파는 것이 제약 아래 최대 수익
      assertThat(timing.getValue().buyDate()).isEqualTo(LocalDate.parse("2026-07-02"));
      assertThat(timing.getValue().sellDate()).isEqualTo(LocalDate.parse("2026-07-28"));
      assertThat(timing.getValue().sellDate()).isAfterOrEqualTo(timing.getValue().buyDate());
    }

    @Test
    @DisplayName("환율을 직접 넣으면 시장 환율이 아니라 넣은 환율로 고른다")
    void optimalTiming_UsesManualFxRates() {
      testSimulationRequest.setPurchaseFxRate(new BigDecimal("1300"));
      testSimulationRequest.setCurrentFxRate(new BigDecimal("1300"));
      // 시장 환율로는 둘째 날 매수 · 셋째 날 매도가 +10.48%
      runWith(List.of(candle("2026-07-01", "100"), candle("2026-07-02", "105"), candle("2026-07-03", "104")),
        Map.of("2026-07-01", new BigDecimal("1500"), "2026-07-02", new BigDecimal("1300"),
          "2026-07-03", new BigDecimal("1450")));

      ArgumentCaptor<OptimalTiming> timing = ArgumentCaptor.forClass(OptimalTiming.class);
      verify(responseMapper).toSimulationResponse(any(SimulationRequest.class), any(SimulationCalculationResult.class),
        timing.capture(), any(LocalDate.class));

      assertThat(timing.getValue().buyDate()).isEqualTo(LocalDate.parse("2026-07-01"));
      assertThat(timing.getValue().sellDate()).isEqualTo(LocalDate.parse("2026-07-02"));
      assertThat(timing.getValue().returnPercent()).isEqualByComparingTo("5");
    }

    @Test
    @DisplayName("저점이 먼저 오면 저점 매수 고점 매도를 그대로 고른다")
    void optimalTiming_PicksLowThenHigh() {
      runWith(List.of(
        candle("2025-01-02", "248.62"),
        candle("2025-04-08", "171.37"),
        candle("2026-07-28", "339.79")
      ));


      ArgumentCaptor<OptimalTiming> timing = ArgumentCaptor.forClass(OptimalTiming.class);
      verify(responseMapper).toSimulationResponse(any(SimulationRequest.class), any(SimulationCalculationResult.class),
        timing.capture(), any(LocalDate.class));

      assertThat(timing.getValue().buyDate()).isEqualTo(LocalDate.parse("2025-04-08"));
      assertThat(timing.getValue().sellDate()).isEqualTo(LocalDate.parse("2026-07-28"));
    }

    @Test
    @DisplayName("내내 하락하면 매수일과 매도일이 같고 수익률이 0 이다")
    void optimalTiming_AllDownhill_ReturnsZero() {
      runWith(List.of(
        candle("2026-01-02", "300.00"),
        candle("2026-02-02", "250.00"),
        candle("2026-03-02", "200.00")
      ));


      ArgumentCaptor<OptimalTiming> timing = ArgumentCaptor.forClass(OptimalTiming.class);
      verify(responseMapper).toSimulationResponse(any(SimulationRequest.class), any(SimulationCalculationResult.class),
        timing.capture(), any(LocalDate.class));

      assertThat(timing.getValue().buyDate()).isEqualTo(timing.getValue().sellDate());
      assertThat(timing.getValue().returnPercent()).isEqualByComparingTo(BigDecimal.ZERO);
    }

    @Test
    @DisplayName("원화 주가(종가 × 같은 날 환율)로 가장 싸게 사서 가장 비싸게 파는 날을 고르고 수익률도 원화로 낸다")
    void optimalTiming_KrwPrice() {
      // 달러로는 1/5 최저 · 10/13 최고, 환율을 곱하면 1/9 가 더 싸고 10/28 이 더 비쌈
      runWith(List.of(
        candle("2023-01-05", "222.31"),
        candle("2023-01-09", "227.12"),
        candle("2025-10-28", "542.07"),
        candle("2026-10-13", "543.45")
      ), Map.of(
        "2023-01-05", new BigDecimal("1274.16"),
        "2023-01-09", new BigDecimal("1239.25"),
        "2025-10-28", new BigDecimal("1431.40"),
        "2026-10-13", new BigDecimal("1335.80")));


      ArgumentCaptor<OptimalTiming> timing = ArgumentCaptor.forClass(OptimalTiming.class);
      verify(responseMapper).toSimulationResponse(any(SimulationRequest.class), any(SimulationCalculationResult.class),
        timing.capture(), any(LocalDate.class));

      assertThat(timing.getValue().buyDate()).isEqualTo(LocalDate.parse("2023-01-09"));
      assertThat(timing.getValue().sellDate()).isEqualTo(LocalDate.parse("2025-10-28"));
      // 매수가 · 매도가는 매수일 · 매도일 달러 종가
      assertThat(timing.getValue().buyPrice()).isEqualByComparingTo("227.12");
      assertThat(timing.getValue().sellPrice()).isEqualByComparingTo("542.07");
      // 542.07 × 1431.40 / (227.12 × 1239.25) - 1
      assertThat(timing.getValue().returnPercent()).isEqualByComparingTo("175.68");
    }

    @Test
    @DisplayName("환율 기록 전 날은 첫 기록 환율로 원화 주가를 셈한다")
    void optimalTiming_FxBeforeFirstRecord() {
      // 1/5 는 환율 기록 전, 첫 기록 1000 으로 세면 1/5 가 가장 쌈
      runWith(List.of(
        candle("2023-01-05", "95.00"),
        candle("2023-01-09", "100.00"),
        candle("2023-03-01", "110.00")
      ), Map.of(
        "2023-01-09", new BigDecimal("1000"),
        "2023-03-01", new BigDecimal("1000")));

      ArgumentCaptor<OptimalTiming> timing = ArgumentCaptor.forClass(OptimalTiming.class);
      verify(responseMapper).toSimulationResponse(any(SimulationRequest.class), any(SimulationCalculationResult.class),
        timing.capture(), any(LocalDate.class));

      assertThat(timing.getValue().buyDate()).isEqualTo(LocalDate.parse("2023-01-05"));
      // 110 / 95 - 1
      assertThat(timing.getValue().returnPercent()).isEqualByComparingTo("15.79");
    }

    @Test
    @DisplayName("응답이 날짜 순서로 오지 않아도 결과가 같다")
    void optimalTiming_UnsortedInput_SameResult() {
      runWith(List.of(
        candle("2026-08-12", "302.25"),
        candle("2026-07-02", "308.36"),
        candle("2026-08-26", "312.84"),
        candle("2026-07-28", "339.79")
      ));


      ArgumentCaptor<OptimalTiming> timing = ArgumentCaptor.forClass(OptimalTiming.class);
      verify(responseMapper).toSimulationResponse(any(SimulationRequest.class), any(SimulationCalculationResult.class),
        timing.capture(), any(LocalDate.class));

      assertThat(timing.getValue().buyDate()).isEqualTo(LocalDate.parse("2026-07-02"));
      assertThat(timing.getValue().sellDate()).isEqualTo(LocalDate.parse("2026-07-28"));
    }
  }

  @Nested
  @DisplayName("매도일 평가")
  class SaleDateTests {

    private final LocalDate purchaseDate = LocalDate.of(2024, 1, 15);
    private final LocalDate saleDate = LocalDate.of(2024, 6, 14);
    private TradingSimulationServiceImpl service;

    @BeforeEach
    void setUpService() {
      service = new TradingSimulationServiceImpl(marketDataPort, new ResponseMapper(), backtestHistoryRecorder, Clock.systemDefaultZone());
    }

    private SimulationRequest request(LocalDate sale, boolean reinvest) {
      return SimulationRequest.builder().dividendTaxRate(BigDecimal.ZERO)
        .symbol(TEST_SYMBOL)
        .purchaseDate(purchaseDate)
        .saleDate(sale)
        .investmentAmount(new BigDecimal("1300000"))
        .reinvestDividends(reinvest)
        .build();
    }

    private void stubPurchase() {
      given(marketDataPort.getOHLCPrice(TEST_SYMBOL, "2024-01-15"))
        .willReturn(createOHLCPrice(TEST_SYMBOL, purchaseDate, new BigDecimal("100.00"), true));
      given(marketDataPort.getFxRate("2024-01-15"))
        .willReturn(new FxRateDto(purchaseDate, new BigDecimal("1300")));
    }

    private void stubSale() {
      given(marketDataPort.getOHLCPrice(TEST_SYMBOL, "2024-06-14"))
        .willReturn(createOHLCPrice(TEST_SYMBOL, saleDate, new BigDecimal("150.00"), true));
      stubSaleFx();
    }

    private void stubSaleFx() {
      given(marketDataPort.getFxRate("2024-06-14"))
        .willReturn(new FxRateDto(saleDate, new BigDecimal("1350")));
    }

    private DividendDto dividend(LocalDate exDate) {
      return new DividendDto(TEST_SYMBOL, exDate, exDate.plusDays(5), null,
        new BigDecimal("1.00"), "USD", "test");
    }

    @Test
    @DisplayName("과거 매도일이면 매도일 조정 종가 · 환율로 평가하고 평가일을 매도일로 둔다")
    void pastSaleDate_ValuesAtSaleDate() {
      stubPurchase();
      stubSale();
      given(marketDataPort.getDividendHistory(TEST_SYMBOL, "2024-01-15", "2024-06-14"))
        .willReturn(Collections.emptyList());
      given(marketDataPort.getOHLCPriceRange(TEST_SYMBOL, "2024-01-10", "2024-06-14"))
        .willReturn(List.of());

      SimulationResponse response = service.runSimulation(request(saleDate, false), false);

      assertThat(response.getCurrentDate()).isEqualTo(saleDate);
      assertThat(response.getCurrentPrice()).isEqualByComparingTo("150.00");
      assertThat(response.getCurrentFxRate()).isEqualByComparingTo("1350");
      verify(marketDataPort, never()).getCurrentPrice(any());
      verify(marketDataPort, never()).getLatestFxRate();
    }

    @Test
    @DisplayName("매도일이 없으면 현재가 · 최신 환율로 오늘 평가한다")
    void noSaleDate_ValuesToday() {
      String today = LocalDate.now().toString();
      stubPurchase();
      given(marketDataPort.getCurrentPrice(TEST_SYMBOL))
        .willReturn(createCurrentPrice(TEST_SYMBOL, new BigDecimal("230.00")));
      given(marketDataPort.getLatestFxRate())
        .willReturn(new FxRateDto(LocalDate.now(), new BigDecimal("1320")));
      given(marketDataPort.getDividendHistory(TEST_SYMBOL, "2024-01-15", today))
        .willReturn(Collections.emptyList());
      given(marketDataPort.getOHLCPriceRange(TEST_SYMBOL, "2024-01-10", today))
        .willReturn(List.of());

      SimulationResponse response = service.runSimulation(request(null, false), false);

      assertThat(response.getCurrentDate()).isEqualTo(LocalDate.now());
      assertThat(response.getCurrentPrice()).isEqualByComparingTo("230.00");
      assertThat(response.getCurrentFxRate()).isEqualByComparingTo("1320");
    }

    @Test
    @DisplayName("매도일이 매수일보다 앞서면 시세를 부르기 전에 막는다")
    void saleDateBeforePurchase_Throws() {
      assertThatThrownBy(() ->
        service.runSimulation(request(LocalDate.of(2024, 1, 14), false), false))
        .isInstanceOf(BacktestException.class)
        .extracting("code")
        .isEqualTo(BacktestResponse.STRATEGY_DATE_RANGE_INVALID);
      verify(marketDataPort, never()).getOHLCPrice(any(), any());
    }

    @ParameterizedTest(name = "매도일 {0}일 뒤")
    @NullSource
    @ValueSource(ints = {2})
    @DisplayName("매수일이 오늘 뒤면 매도일이 있든 없든 시세를 부르기 전에 막는다")
    void purchaseDateInFuture_Throws(Integer saleDays) {
      LocalDate today = LocalDate.now();
      SimulationRequest request = SimulationRequest.builder().symbol(TEST_SYMBOL).purchaseDate(today.plusDays(1))
        .saleDate(saleDays == null ? null : today.plusDays(saleDays)).investmentAmount(new BigDecimal("1000000")).build();

      assertThatThrownBy(() -> service.runSimulation(request, false))
        .isInstanceOf(BacktestException.class)
        .extracting("code")
        .isEqualTo(BacktestResponse.PURCHASE_DATE_IN_FUTURE);
      verifyNoInteractions(marketDataPort);
    }

    @ParameterizedTest(name = "매도일 {0}")
    @NullSource
    @ValueSource(strings = "2024-06-14")
    @DisplayName("매수일이 가장 이른 시작일보다 앞서면 매도일이 있든 없든 시세를 부르기 전에 막는다")
    void purchaseDateTooEarly_Throws(LocalDate sale) {
      SimulationRequest request = SimulationRequest.builder().symbol(TEST_SYMBOL).purchaseDate(LocalDate.of(1899, 12, 31))
        .saleDate(sale).investmentAmount(new BigDecimal("1000000")).build();

      assertThatThrownBy(() -> service.runSimulation(request, false))
        .isInstanceOf(BacktestException.class)
        .extracting("code")
        .isEqualTo(BacktestResponse.STRATEGY_START_DATE_TOO_EARLY);
      verifyNoInteractions(marketDataPort);
    }

    @Test
    @DisplayName("배당 재투자는 매도일까지의 배당만 쓴다")
    void reinvest_OnlyUntilSaleDate() {
      stubPurchase();
      stubSaleFx();
      given(marketDataPort.getDividendHistory(TEST_SYMBOL, "2024-01-15", "2024-06-14"))
        .willReturn(List.of(dividend(LocalDate.of(2024, 5, 10)), dividend(LocalDate.of(2024, 8, 9))));
      given(marketDataPort.getOHLCPriceRange(eq(TEST_SYMBOL), anyString(), anyString()))
        .willReturn(List.of(createOHLCPrice(TEST_SYMBOL, LocalDate.of(2024, 5, 10),
          new BigDecimal("120.00"), true)));

      SimulationResponse response = service.runSimulation(request(saleDate, true), false);

      assertThat(response.getDividendReinvestDates()).containsExactly(LocalDate.of(2024, 5, 10));
    }

    @Test
    @DisplayName("매수가 · 평가가는 매수일 5일 전부터 받은 기간 일봉에서 찾고 날짜별 시세를 부르지 않는다")
    void purchaseAndSale_FromOneRange() {
      given(marketDataPort.getOHLCPriceRange(eq(TEST_SYMBOL), anyString(), anyString()))
        .willReturn(List.of(
          createOHLCPrice(TEST_SYMBOL, purchaseDate, new BigDecimal("100.00"), true),
          createOHLCPrice(TEST_SYMBOL, saleDate, new BigDecimal("150.00"), true)));
      given(marketDataPort.getFxRate("2024-01-15"))
        .willReturn(new FxRateDto(purchaseDate, new BigDecimal("1300")));
      given(marketDataPort.getFxRate("2024-06-14"))
        .willReturn(new FxRateDto(saleDate, new BigDecimal("1350")));
      given(marketDataPort.getDividendHistory(TEST_SYMBOL, "2024-01-15", "2024-06-14"))
        .willReturn(Collections.emptyList());

      SimulationResponse response = service.runSimulation(request(saleDate, false), false);

      assertThat(response.getPurchasePrice()).isEqualByComparingTo("100.00");
      assertThat(response.getCurrentPrice()).isEqualByComparingTo("150.00");
      verify(marketDataPort).getOHLCPriceRange(TEST_SYMBOL, "2024-01-10", "2024-06-14");
      verify(marketDataPort, never()).getOHLCPrice(any(), any());
    }

    @Test
    @DisplayName("재투자 날 주가 · 최적 타이밍도 같은 기간 일봉을 써서 기간 시세 조회는 한 번이다")
    void dividendAndOptimalTiming_ReuseRange() {
      given(marketDataPort.getOHLCPriceRange(eq(TEST_SYMBOL), anyString(), anyString()))
        .willReturn(List.of(
          createOHLCPrice(TEST_SYMBOL, purchaseDate, new BigDecimal("100.00"), true),
          createOHLCPrice(TEST_SYMBOL, LocalDate.of(2024, 5, 10), new BigDecimal("120.00"), true),
          createOHLCPrice(TEST_SYMBOL, saleDate, new BigDecimal("150.00"), true)));
      given(marketDataPort.getFxRate("2024-01-15"))
        .willReturn(new FxRateDto(purchaseDate, new BigDecimal("1300")));
      given(marketDataPort.getFxRate("2024-06-14"))
        .willReturn(new FxRateDto(saleDate, new BigDecimal("1350")));
      given(marketDataPort.getDividendHistory(TEST_SYMBOL, "2024-01-15", "2024-06-14"))
        .willReturn(List.of(dividend(LocalDate.of(2024, 5, 10))));

      SimulationResponse response = service.runSimulation(request(saleDate, true), false);

      assertThat(response.getDividendReinvestDates()).containsExactly(saleDate);
      assertThat(response.getOptimalBuyDate()).isEqualTo(purchaseDate);
      assertThat(response.getOptimalSellDate()).isEqualTo(saleDate);
      verify(marketDataPort, times(1)).getOHLCPriceRange(eq(TEST_SYMBOL), anyString(), anyString());
      verify(marketDataPort, never()).getOHLCPrice(any(), any());
    }
  }


  // === Helper Methods ===

  private OHLCPriceDto createOHLCPrice(String symbol, LocalDate date, BigDecimal closePrice,
                                       boolean available) {
    return new OHLCPriceDto(
      symbol,
      date,
      closePrice.subtract(new BigDecimal("5.00")),  // openPrice
      closePrice.add(new BigDecimal("10.00")),      // highPrice
      closePrice.subtract(new BigDecimal("8.00")),  // lowPrice
      closePrice,                                    // closePrice
      null,                                          // adjustedClose
      1000000L,                                      // volume
      "USD",                                         // currency
      available                                      // available
    );
  }

  private StockPriceDto createCurrentPrice(String symbol, BigDecimal currentPrice) {
    return new StockPriceDto(
      symbol,                                          // symbol
      "Test Stock",                                    // name
      currentPrice,                                    // currentPrice
      currentPrice.subtract(new BigDecimal("2.00")),  // previousClose
      new BigDecimal("2.00"),                          // change
      new BigDecimal("0.87"),                          // changePercent
      null,                                            // volume
      null,                                            // date
      LocalDateTime.now(),                             // lastUpdated
      null,                                            // openPrice
      null,                                            // highPrice
      null,                                            // lowPrice
      null,                                            // closePrice
      null,                                            // adjustedClose
      "USD",                                           // currency
      true,                                            // available
      null,                                            // assetType
      null                                             // marketCap
    );
  }

  private SimulationResponse createSimulationResponse() {
    return SimulationResponse.builder()
      .symbol(TEST_SYMBOL)
      .purchaseDate(LocalDate.of(2024, 1, 15))
      .currentDate(LocalDate.now())
      .investmentAmount(new BigDecimal("1000000"))
      .purchasePrice(new BigDecimal("180.00"))
      .shares(new BigDecimal("41.7"))
      .currentPrice(new BigDecimal("230.00"))
      .currentValue(new BigDecimal("9591.00"))
      .stockReturn(new BigDecimal("2085.00"))
      .stockReturnPercent(new BigDecimal("27.78"))
      .purchaseFxRate(new BigDecimal("1300.00"))
      .currentFxRate(new BigDecimal("1320.00"))
      .fxReturn(new BigDecimal("20.00"))
      .fxReturnPercent(new BigDecimal("1.54"))
      .totalDividends(BigDecimal.ZERO)
      .dividendYield(BigDecimal.ZERO)
      .tradingFee(new BigDecimal("18.82"))
      .remainingCash(new BigDecimal("498.17"))
      .totalReturnPercent(new BigDecimal("29.32"))
      .currentValueKrw(new BigDecimal("12660120"))
      .remainingCashKrw(new BigDecimal("657588"))
      .totalAssetKrw(new BigDecimal("13317708"))
      .totalReturnKrw(new BigDecimal("3317708"))
      .build();
  }

  @Nested
  @DisplayName("휴장일 매수")
  class HolidayPurchaseTests {

    private TradingSimulationServiceImpl service;

    @BeforeEach
    void setUpService() {
      service = new TradingSimulationServiceImpl(marketDataPort, new ResponseMapper(), backtestHistoryRecorder, Clock.systemDefaultZone());
    }

    private void stubPrice(String date, String close) {
      given(marketDataPort.getOHLCPrice(TEST_SYMBOL, date))
        .willReturn(createOHLCPrice(TEST_SYMBOL, LocalDate.parse(date), new BigDecimal(close), true));
    }

    private void stubClosed(String date) {
      given(marketDataPort.getOHLCPrice(TEST_SYMBOL, date))
        .willReturn(createOHLCPrice(TEST_SYMBOL, LocalDate.parse(date), BigDecimal.TEN, false));
    }

    private void stubFx(String date, String rate) {
      given(marketDataPort.getFxRate(date)).willReturn(new FxRateDto(LocalDate.parse(date), new BigDecimal(rate)));
    }

    private SimulationResponse run(String purchaseDate, String saleDate, String amount) {
      return service.runSimulation(SimulationRequest.builder().dividendTaxRate(BigDecimal.ZERO).symbol(TEST_SYMBOL)
        .purchaseDate(LocalDate.parse(purchaseDate)).saleDate(LocalDate.parse(saleDate))
        .investmentAmount(new BigDecimal(amount)).build(), false);
    }

    @Test
    @DisplayName("휴장일에 사면 다음 거래일 종가 · 환율로 사고, 응답의 매수일도 다음 거래일이다")
    void buysOnNextTradingDay() {
      // 1/1(일) · 1/2(휴장) 다음 거래일 1/3, 직전 거래일 12/30 시세 · 환율은 안 씀
      stubClosed("2023-01-01");
      stubClosed("2023-01-02");
      stubPrice("2023-01-03", "125.00");
      stubFx("2023-01-03", "1250");
      lenient().when(marketDataPort.getOHLCPrice(TEST_SYMBOL, "2022-12-30"))
        .thenReturn(createOHLCPrice(TEST_SYMBOL, LocalDate.of(2022, 12, 30), new BigDecimal("129.93"), true));
      lenient().when(marketDataPort.getFxRate("2023-01-01"))
        .thenReturn(new FxRateDto(LocalDate.of(2023, 1, 1), new BigDecimal("1261.87")));
      stubPrice("2023-06-30", "190.00");
      stubFx("2023-06-30", "1300");

      SimulationResponse response = run("2023-01-01", "2023-06-30", "1250000");

      // 125만원 ÷ 1250 = 1000달러 → 125달러에 8주
      assertThat(response.getPurchasePrice()).isEqualByComparingTo("125.00");
      assertThat(response.getPurchaseFxRate()).isEqualByComparingTo("1250");
      assertThat(response.getShares()).isEqualByComparingTo("8");
      assertThat(response.getPurchaseDate()).isEqualTo(LocalDate.of(2023, 1, 3));
    }

    @Test
    @DisplayName("평가일까지 다음 거래일이 없으면 매수일 직전 거래일 종가로 산다")
    void buysOnPreviousTradingDayWhenNoNextBeforeValuation() {
      // 6/3(토)에 사서 6/4(일)에 평가, 그 사이 거래일이 없어 6/2(금) 종가
      stubClosed("2023-06-03");
      stubClosed("2023-06-04");
      stubPrice("2023-06-02", "180.00");
      stubFx("2023-06-02", "1300");
      stubFx("2023-06-04", "1300");
      lenient().when(marketDataPort.getFxRate("2023-06-03"))
        .thenReturn(new FxRateDto(LocalDate.of(2023, 6, 3), new BigDecimal("1300")));

      SimulationResponse response = run("2023-06-03", "2023-06-04", "1300000");

      assertThat(response.getPurchasePrice()).isEqualByComparingTo("180.00");
      assertThat(response.getPurchaseDate()).isEqualTo(LocalDate.of(2023, 6, 2));
    }
  }

  @Nested
  @DisplayName("배당 재투자 세부 · 최적 시점 실패")
  class ReinvestDetailTests {

    private final LocalDate purchaseDate = LocalDate.of(2024, 1, 15);
    private final LocalDate saleDate = LocalDate.of(2024, 6, 14);
    private final LocalDate exDate = LocalDate.of(2024, 5, 10);
    private TradingSimulationServiceImpl service;

    @BeforeEach
    void setUpService() {
      service = new TradingSimulationServiceImpl(marketDataPort, new ResponseMapper(), backtestHistoryRecorder, Clock.systemDefaultZone());
    }

    // 130만원 · 환율 1300 · 매수가 100 → 10주, 매도일 평가가 150
    private SimulationRequest request(boolean reinvest, String taxRate) {
      return SimulationRequest.builder().dividendTaxRate(BigDecimal.ZERO).symbol(TEST_SYMBOL).purchaseDate(purchaseDate).saleDate(saleDate)
        .investmentAmount(new BigDecimal("1300000")).reinvestDividends(reinvest)
        .dividendTaxRate(new BigDecimal(taxRate)).build();
    }

    private void stubPurchaseAndSale() {
      stubPurchaseAndFx();
      given(marketDataPort.getOHLCPrice(TEST_SYMBOL, "2024-06-14"))
        .willReturn(createOHLCPrice(TEST_SYMBOL, saleDate, new BigDecimal("150.00"), true));
    }

    private void stubPurchaseAndFx() {
      given(marketDataPort.getOHLCPrice(TEST_SYMBOL, "2024-01-15"))
        .willReturn(createOHLCPrice(TEST_SYMBOL, purchaseDate, new BigDecimal("100.00"), true));
      given(marketDataPort.getFxRate("2024-01-15")).willReturn(new FxRateDto(purchaseDate, new BigDecimal("1300")));
      given(marketDataPort.getFxRate("2024-06-14")).willReturn(new FxRateDto(saleDate, new BigDecimal("1300")));
    }

    private void stubDividend(String perShare) {
      given(marketDataPort.getDividendHistory(TEST_SYMBOL, "2024-01-15", "2024-06-14"))
        .willReturn(List.of(new DividendDto(TEST_SYMBOL, exDate, exDate.plusDays(5), null, new BigDecimal(perShare), "USD", "test")));
    }

    @Test
    @DisplayName("원천징수 세율이 있으면 세후 배당으로만 다시 산다")
    void reinvestsAfterTax() {
      stubPurchaseAndFx();
      stubDividend("1.00");
      given(marketDataPort.getOHLCPriceRange(eq(TEST_SYMBOL), anyString(), anyString()))
        .willReturn(List.of(createOHLCPrice(TEST_SYMBOL, exDate.plusDays(5), new BigDecimal("100.00"), true),
          createOHLCPrice(TEST_SYMBOL, saleDate, new BigDecimal("150.00"), true)));

      SimulationResponse response = service.runSimulation(request(true, "0.15"), false);

      // 배당 10달러 - 세금 1.5 = 8.5 달러 → 100 달러에 0.085주
      assertThat(response.getDividendsReinvested()).isEqualByComparingTo("8.50");
      assertThat(response.getShares()).isEqualByComparingTo("10.085");
      // 배당은 주식 수에만 들어가고 현금으로 또 더하지 않는다: 10.085주 × 150달러 × 1300원
      assertThat(response.getTotalAssetKrw()).isEqualByComparingTo("1966575");
      // 총 배당금은 세전 10달러(재투자로 늘어난 10.085주로 다시 곱하지 않음)
      assertThat(response.getTotalDividends()).isEqualByComparingTo("10.00");
    }

    @Test
    @DisplayName("재투자를 켜면 총 배당금은 배당마다 배당락일 전에 산 주식 수로 받은 합이다")
    void totalDividendsUseSharesAtEachExDate() {
      LocalDate firstExDate = LocalDate.of(2024, 3, 8);
      stubPurchaseAndFx();
      given(marketDataPort.getDividendHistory(TEST_SYMBOL, "2024-01-15", "2024-06-14")).willReturn(List.of(
        new DividendDto(TEST_SYMBOL, firstExDate, firstExDate.plusDays(5), null, new BigDecimal("1.00"), "USD", "test"),
        new DividendDto(TEST_SYMBOL, exDate, exDate.plusDays(5), null, new BigDecimal("1.00"), "USD", "test")));
      given(marketDataPort.getOHLCPriceRange(eq(TEST_SYMBOL), anyString(), anyString())).willReturn(List.of(
        createOHLCPrice(TEST_SYMBOL, firstExDate, new BigDecimal("80.00"), true),
        createOHLCPrice(TEST_SYMBOL, firstExDate.plusDays(5), new BigDecimal("100.00"), true),
        createOHLCPrice(TEST_SYMBOL, exDate, new BigDecimal("80.00"), true),
        createOHLCPrice(TEST_SYMBOL, exDate.plusDays(5), new BigDecimal("100.00"), true)));

      SimulationResponse response = service.runSimulation(request(true, "0"), false);

      // 10주에 1달러 → 0.1주 추가, 다음 배당은 10.1주에 1달러(마지막 10.201주로 두 번 곱하지 않음)
      assertThat(response.getShares()).isEqualByComparingTo("10.201");
      assertThat(response.getTotalDividends()).isEqualByComparingTo("20.10");
    }

    @Test
    @DisplayName("재투자를 끄면 세후 배당을 원화로 바꿔 총자산에 더한다")
    void cashDividendAddedToTotalAsset() {
      stubPurchaseAndSale();
      stubDividend("1.00");
      given(marketDataPort.getOHLCPriceRange(eq(TEST_SYMBOL), anyString(), anyString())).willReturn(List.of());

      SimulationResponse noTax = service.runSimulation(request(false, "0"), false);
      SimulationResponse taxed = service.runSimulation(request(false, "0.15"), false);

      // 10주 × 150달러 × 1300원 = 1,950,000원 + 배당 10달러(세후 8.5달러) × 1300원
      assertThat(noTax.getShares()).isEqualByComparingTo("10");
      assertThat(noTax.getTotalAssetKrw()).isEqualByComparingTo("1963000");
      assertThat(taxed.getTotalAssetKrw()).isEqualByComparingTo("1961050");
    }

    @Test
    @DisplayName("기간 일봉이 하나도 없으면 재투자를 켰어도 배당을 현금으로 총자산에 더한다")
    void keepsCashWithoutCandles() {
      stubPurchaseAndSale();
      stubDividend("1.00");
      given(marketDataPort.getOHLCPriceRange(eq(TEST_SYMBOL), anyString(), anyString())).willReturn(List.of());

      SimulationResponse response = service.runSimulation(request(true, "0"), false);

      assertThat(response.getShares()).isEqualByComparingTo("10");
      assertThat(response.getDividendReinvestDates()).isEmpty();
      assertThat(response.getTotalAssetKrw()).isEqualByComparingTo("1963000");
    }

    @Test
    @DisplayName("주당 배당이 0 이면 재투자하지 않는다")
    void skipsZeroDividend() {
      stubPurchaseAndSale();
      stubDividend("0");
      given(marketDataPort.getOHLCPriceRange(eq(TEST_SYMBOL), anyString(), anyString())).willReturn(List.of());

      SimulationResponse response = service.runSimulation(request(true, "0"), false);

      assertThat(response.getDividendReinvestDates()).isEmpty();
      assertThat(response.getShares()).isEqualByComparingTo("10");
    }

    @Test
    @DisplayName("최적 시점 계산이 실패해도 시뮬레이션 결과는 나오고 최적 시점만 빈다")
    void optimalTimingFailureLeavesItEmpty() {
      stubPurchaseAndSale();
      given(marketDataPort.getDividendHistory(TEST_SYMBOL, "2024-01-15", "2024-06-14")).willReturn(List.of());
      given(marketDataPort.getOHLCPriceRange(eq(TEST_SYMBOL), anyString(), anyString()))
        .willThrow(new RuntimeException("range down"));

      SimulationResponse response = service.runSimulation(request(false, "0"), false);

      assertThat(response.getCurrentPrice()).isEqualByComparingTo("150.00");
      assertThat(response.getOptimalBuyDate()).isNull();
      assertThat(response.getOptimalReturnPercent()).isNull();
    }

    @Test
    @DisplayName("재투자를 켜도 배당이 없거나 권리락일 없는 배당뿐이면 주식 수가 그대로다")
    void reinvestWithoutUsableDividends() {
      stubPurchaseAndSale();
      given(marketDataPort.getDividendHistory(TEST_SYMBOL, "2024-01-15", "2024-06-14"))
        .willReturn(List.of())
        .willReturn(List.of(new DividendDto(TEST_SYMBOL, null, null, null, BigDecimal.ONE, "USD", "test")));
      given(marketDataPort.getOHLCPriceRange(eq(TEST_SYMBOL), anyString(), anyString())).willReturn(List.of());

      SimulationResponse noDividends = service.runSimulation(request(true, "0"), false);
      SimulationResponse noExDate = service.runSimulation(request(true, "0"), false);

      assertThat(noDividends.getShares()).isEqualByComparingTo("10");
      assertThat(noExDate.getShares()).isEqualByComparingTo("10");
      assertThat(noExDate.getDividendReinvestDates()).isEmpty();
    }
  }

  @Nested
  @DisplayName("일별 평가 가치 · 지표")
  class DailyValueTests {

    private final LocalDate purchaseDate = LocalDate.of(2024, 1, 15);
    private final LocalDate march = LocalDate.of(2024, 3, 1);
    private final LocalDate april = LocalDate.of(2024, 4, 1);
    private final LocalDate exDate = LocalDate.of(2024, 5, 10);
    private final LocalDate saleDate = LocalDate.of(2024, 6, 14);
    private TradingSimulationServiceImpl service;

    @BeforeEach
    void setUpService() {
      service = new TradingSimulationServiceImpl(marketDataPort, new ResponseMapper(), backtestHistoryRecorder, Clock.systemDefaultZone());
      // 수동 환율 테스트는 시장 환율을 부르지 않음
      lenient().when(marketDataPort.getFxRate("2024-01-15")).thenReturn(new FxRateDto(purchaseDate, new BigDecimal("1300")));
      lenient().when(marketDataPort.getFxRate("2024-06-14")).thenReturn(new FxRateDto(saleDate, new BigDecimal("1300")));
    }

    // 130만원 · 환율 1300 · 매수가 100 → 10주(수수료 없음), 매도일 평가가 150
    private SimulationRequest request(boolean reinvest, String taxRate) {
      return SimulationRequest.builder().dividendTaxRate(BigDecimal.ZERO).symbol(TEST_SYMBOL).purchaseDate(purchaseDate).saleDate(saleDate)
        .investmentAmount(new BigDecimal("1300000")).reinvestDividends(reinvest)
        .dividendTaxRate(new BigDecimal(taxRate)).build();
    }

    private OHLCPriceDto candle(LocalDate date, String close) {
      return createOHLCPrice(TEST_SYMBOL, date, new BigDecimal(close), true);
    }

    private void stubRange(OHLCPriceDto... candles) {
      given(marketDataPort.getOHLCPriceRange(eq(TEST_SYMBOL), anyString(), anyString()))
        .willReturn(List.of(candles));
    }

    // 3월 120달러, 4월 60달러(환율 1400), 매도일 150달러
    private void stubSwing() {
      stubRange(candle(purchaseDate, "100.00"), candle(march, "120.00"), candle(april, "60.00"),
        candle(saleDate, "150.00"));
      given(marketDataPort.getBulkFxRates(anyList())).willReturn(Map.of(
        "2024-01-15", new BigDecimal("1300"), "2024-03-01", new BigDecimal("1300"),
        "2024-04-01", new BigDecimal("1400"), "2024-06-14", new BigDecimal("1300")));
    }

    private void stubDividend() {
      given(marketDataPort.getDividendHistory(TEST_SYMBOL, "2024-01-15", "2024-06-14"))
        .willReturn(List.of(new DividendDto(TEST_SYMBOL, exDate, exDate.plusDays(5), null, new BigDecimal("1.00"),
          "USD", "test")));
      stubRange(candle(purchaseDate, "100.00"), candle(exDate, "100.00"), candle(exDate.plusDays(5), "100.00"),
        candle(saleDate, "150.00"));
    }

    private BigDecimal valueUsdOn(SimulationResponse response, LocalDate date) {
      return response.getDailyValues().stream().filter(v -> v.date().equals(date)).findFirst()
        .map(DailyValue::valueUsd).orElseThrow();
    }

    @Test
    @DisplayName("날마다 주식 수 × 종가를 같은 날 환율로 바꾼 값을 싣고, 평가일은 총자산이다")
    void dailyValuesFollowCloseAndFx() {
      stubSwing();

      SimulationResponse response = service.runSimulation(request(false, "0"), false);

      assertThat(response.getDailyValues()).extracting(DailyValue::date)
        .containsExactly(purchaseDate, march, april, saleDate);
      assertThat(response.getDailyValues()).extracting(DailyValue::valueUsd)
        .usingElementComparator(BigDecimal::compareTo)
        .containsExactly(new BigDecimal("1000"), new BigDecimal("1200"), new BigDecimal("600"), new BigDecimal("1500"));
      // 4월은 600달러 × 1400원, 매도일은 총자산 10주 × 150달러 × 1300원
      assertThat(response.getDailyValues()).extracting(DailyValue::valueKrw)
        .usingElementComparator(BigDecimal::compareTo)
        .containsExactly(new BigDecimal("1300000"), new BigDecimal("1560000"), new BigDecimal("840000"),
          new BigDecimal("1950000"));
    }

    @Test
    @DisplayName("양도세를 켜도 팔지 않으면 연도 없이 세금 0 이고 세후 평가 · 수익률은 총 자산 · 총 수익률이며, 비우면 싣지 않는다")
    void capitalGainsTaxWithoutSale() {
      stubSwing();

      SimulationResponse response = service.runSimulation(SimulationRequest.builder().dividendTaxRate(BigDecimal.ZERO).symbol(TEST_SYMBOL)
        .purchaseDate(purchaseDate).saleDate(saleDate).investmentAmount(new BigDecimal("1300000"))
        .capitalGainsTax(true).build(), false);

      assertThat(response.getCapitalGainsTax().years()).isEmpty();
      assertThat(response.getCapitalGainsTax().totalTaxKrw()).isEqualByComparingTo("0");
      assertThat(response.getCapitalGainsTax().stockKrw()).isEqualByComparingTo(response.getCurrentValueKrw());
      assertThat(response.getCapitalGainsTax().afterTaxValueKrw()).isEqualByComparingTo(response.getTotalAssetKrw());
      assertThat(response.getCapitalGainsTax().afterTaxReturnPercent())
        .isEqualByComparingTo(response.getTotalReturnPercent());
      assertThat(service.runSimulation(request(false, "0"), false).getCapitalGainsTax()).isNull();
    }

    @Test
    @DisplayName("기간 끝 매도를 고르면 마지막 거래일 종가에 수수료를 빼고 전량 팔아 주식 0 · 판 돈 현금이고, 결제된 해의 양도세는 납부일이 기간 뒤라 남은 양도세로 뺀다")
    void sellAtEnd() {
      // 일요일 평가라 마지막 거래일은 6월 14일
      LocalDate sunday = LocalDate.of(2024, 6, 16);
      given(marketDataPort.getFxRate("2024-06-16")).willReturn(new FxRateDto(sunday, new BigDecimal("1300")));
      stubSwing();

      SimulationResponse response = service.runSimulation(SimulationRequest.builder().dividendTaxRate(BigDecimal.ZERO).symbol(TEST_SYMBOL)
        .purchaseDate(purchaseDate).saleDate(sunday).investmentAmount(new BigDecimal("13000000"))
        .tradingFeeRate(new BigDecimal("0.01")).periodEnd(PeriodEnd.SELL_AT_END).capitalGainsTax(true).build(), false);

      // 1만 달러에서 수수료 100달러를 빼고 99주, 99주 × 150달러 - 수수료 148.50달러
      assertThat(response.getShares()).isEqualByComparingTo("99");
      assertThat(response.getCurrentValue()).isEqualByComparingTo("0");
      assertThat(response.getCurrentValueKrw()).isEqualByComparingTo("0");
      assertThat(response.getRemainingCash()).isEqualByComparingTo("14701.50");
      assertThat(response.getTradingFee()).isEqualByComparingTo("248.50");
      assertThat(response.getTotalAssetKrw()).isEqualByComparingTo("19111950");
      assertThat(valueUsdOn(response, saleDate)).isEqualByComparingTo("14701.50");
      // 1911만 1,950원 - 1만 달러 × 1300원, 250만원 공제 뒤 22%
      assertThat(response.getCapitalGainsTax().years()).containsExactly(
        new CapitalGainsTax.Year(2024, new BigDecimal("6111950"), new BigDecimal("2500000"), new BigDecimal("794629"),
          null, BigDecimal.ZERO));
      assertThat(response.getCapitalGainsTax().paidTaxKrw()).isEqualByComparingTo("0");
      assertThat(response.getCapitalGainsTax().unpaidTaxKrw()).isEqualByComparingTo("794629");
      assertThat(response.getCapitalGainsTax().cashKrw()).isEqualByComparingTo("19111950");
      assertThat(response.getCapitalGainsTax().stockKrw()).isEqualByComparingTo("0");
      assertThat(response.getCapitalGainsTax().afterTaxValueKrw()).isEqualByComparingTo("18317321");
      // 판 날 뒤 배당은 받지 않음
      verify(marketDataPort).getDividendHistory(TEST_SYMBOL, "2024-01-15", "2024-06-14");
    }

    @Test
    @DisplayName("양도세를 켜고 12월 31일 기간 끝에 팔면 그 이익은 결제된 다음 해 몫이다")
    void sellAtEndOnDecember31() {
      LocalDate december31 = LocalDate.of(2024, 12, 31);
      given(marketDataPort.getFxRate("2024-12-31")).willReturn(new FxRateDto(december31, new BigDecimal("1300")));
      stubRange(candle(purchaseDate, "100.00"), candle(december31, "150.00"));
      given(marketDataPort.getBulkFxRates(anyList())).willReturn(Map.of(
        "2024-01-15", new BigDecimal("1300"), "2024-12-31", new BigDecimal("1300")));

      SimulationResponse response = service.runSimulation(SimulationRequest.builder().dividendTaxRate(BigDecimal.ZERO).symbol(TEST_SYMBOL)
        .purchaseDate(purchaseDate).saleDate(december31).investmentAmount(new BigDecimal("1300000"))
        .periodEnd(PeriodEnd.SELL_AT_END).capitalGainsTax(true).build(), false);

      assertThat(response.getCapitalGainsTax().years()).extracting(CapitalGainsTax.Year::year).containsExactly(2025);
    }

    @Test
    @DisplayName("연말 정리를 켜면 해마다 결제가 같은 해 안에 끝나는 마지막 거래일에 공제를 채울 만큼 팔고 다시 산 거래와 기간 끝 매도를 싣고, 끄면 거래를 싣지 않는다")
    void yearEndHarvestTransactions() {
      LocalDate bought = LocalDate.of(2021, 1, 15);
      LocalDate end = LocalDate.of(2024, 1, 31);
      given(marketDataPort.getFxRate(anyString())).willReturn(new FxRateDto(bought, new BigDecimal("1300")));
      given(marketDataPort.getBulkFxRates(anyList())).willAnswer(invocation -> {
        List<String> dates = invocation.getArgument(0);
        return dates.stream().distinct().collect(Collectors.toMap(date -> date, date -> new BigDecimal("1300")));
      });
      stubRange(candle(bought, "100.00"), candle(LocalDate.of(2021, 12, 28), "150.00"), candle(LocalDate.of(2021, 12, 29), "150.00"),
        candle(LocalDate.of(2021, 12, 30), "150.00"), candle(LocalDate.of(2021, 12, 31), "150.00"),
        candle(LocalDate.of(2022, 12, 27), "200.00"), candle(LocalDate.of(2022, 12, 28), "200.00"), candle(LocalDate.of(2022, 12, 29), "200.00"),
        candle(LocalDate.of(2022, 12, 30), "200.00"), candle(LocalDate.of(2023, 12, 26), "250.00"), candle(LocalDate.of(2023, 12, 27), "250.00"),
        candle(LocalDate.of(2023, 12, 28), "250.00"), candle(LocalDate.of(2023, 12, 29), "250.00"),
        candle(end, "260.00"));
      SimulationRequest.SimulationRequestBuilder<?, ?> request = SimulationRequest.builder().dividendTaxRate(BigDecimal.ZERO).symbol(TEST_SYMBOL)
        .purchaseDate(bought).saleDate(end).investmentAmount(new BigDecimal("13000000"))
        .periodEnd(PeriodEnd.SELL_AT_END).capitalGainsTax(true);

      SimulationResponse harvested = service.runSimulation(request.yearEndHarvest(true).build(), false);
      SimulationResponse held = service.runSimulation(request.yearEndHarvest(false).build(), false);

      assertThat(harvested.getTransactions())
        .extracting(com.muscat.backtest.domain.model.StrategyTransaction::tradedOn,
          com.muscat.backtest.domain.model.StrategyTransaction::getTrigger)
        .containsExactly(
          org.assertj.core.groups.Tuple.tuple(LocalDate.of(2021, 12, 28), "공제 채우기 매도"),
          org.assertj.core.groups.Tuple.tuple(LocalDate.of(2021, 12, 28), "공제 채우기 재매수"),
          org.assertj.core.groups.Tuple.tuple(LocalDate.of(2022, 12, 27), "공제 채우기 매도"),
          org.assertj.core.groups.Tuple.tuple(LocalDate.of(2022, 12, 27), "공제 채우기 재매수"),
          org.assertj.core.groups.Tuple.tuple(LocalDate.of(2023, 12, 26), "공제 채우기 매도"),
          org.assertj.core.groups.Tuple.tuple(LocalDate.of(2023, 12, 26), "공제 채우기 재매수"),
          org.assertj.core.groups.Tuple.tuple(end, "기간 끝 매도"));
      // 100주가 150달러, 주당 이익 6만 5,000원(150 × 1300 - 13만원), 250만원 ÷ 6만 5,000원
      assertThat(harvested.getTransactions().getFirst().getShares()).isEqualByComparingTo("-38.46153846");
      assertThat(harvested.getShares()).isEqualByComparingTo("100");
      assertThat(harvested.getCapitalGainsTax().years()).filteredOn(year -> year.year() < 2024).hasSize(3)
        .allSatisfy(year -> {
          assertThat(year.realizedGainKrw()).isEqualByComparingTo("2500000");
          assertThat(year.taxKrw()).isEqualByComparingTo("0");
        });
      // 끝에 팔아 2080만원 이익 가운데 750만원은 해마다 공제 안에서 실현
      assertThat(harvested.getCapitalGainsTax().totalTaxKrw()).isEqualByComparingTo("2376000");
      assertThat(held.getCapitalGainsTax().totalTaxKrw()).isEqualByComparingTo("4026000");
      assertThat(held.getTransactions()).isNull();
    }

    @Test
    @DisplayName("2년 이상이면 연말마다 공제를 채울 때와 아닐 때의 세금 · 손에 쥐는 돈을 싣고, 2년이 안 되면 싣지 않는다")
    void yearEndHarvestComparison() {
      LocalDate bought = LocalDate.of(2021, 1, 15);
      LocalDate end = LocalDate.of(2024, 1, 31);
      given(marketDataPort.getFxRate(anyString())).willReturn(new FxRateDto(bought, new BigDecimal("1300")));
      given(marketDataPort.getBulkFxRates(anyList())).willAnswer(invocation -> {
        List<String> dates = invocation.getArgument(0);
        return dates.stream().distinct().collect(Collectors.toMap(date -> date, date -> new BigDecimal("1300")));
      });
      stubRange(candle(bought, "100.00"), candle(LocalDate.of(2021, 12, 28), "150.00"), candle(LocalDate.of(2021, 12, 29), "150.00"),
        candle(LocalDate.of(2021, 12, 30), "150.00"), candle(LocalDate.of(2021, 12, 31), "150.00"),
        candle(LocalDate.of(2022, 12, 27), "200.00"), candle(LocalDate.of(2022, 12, 28), "200.00"), candle(LocalDate.of(2022, 12, 29), "200.00"),
        candle(LocalDate.of(2022, 12, 30), "200.00"), candle(LocalDate.of(2023, 1, 13), "210.00"),
        candle(LocalDate.of(2023, 12, 26), "250.00"), candle(LocalDate.of(2023, 12, 27), "250.00"),
        candle(LocalDate.of(2023, 12, 28), "250.00"), candle(LocalDate.of(2023, 12, 29), "250.00"), candle(end, "260.00"));
      SimulationRequest.SimulationRequestBuilder<?, ?> request = SimulationRequest.builder().dividendTaxRate(BigDecimal.ZERO).symbol(TEST_SYMBOL)
        .purchaseDate(bought).investmentAmount(new BigDecimal("13000000")).capitalGainsTax(true).yearEndHarvest(true);

      SimulationResponse held = service.runSimulation(request.saleDate(end).build());
      SimulationResponse shortPeriod = service.runSimulation(request.saleDate(LocalDate.of(2023, 1, 13)).build());

      // 끝까지 보유는 연말 정리만 팔아 세금 0, 기간 끝 매도 사본은 2080만원 이익을 한 번에 · 연말 정리 뒤 1330만원
      assertThat(held.getCapitalGainsTax().totalTaxKrw()).isEqualByComparingTo("0");
      YearEndComparison yearEnd = held.getSellToday().yearEnd();
      assertThat(yearEnd.without().taxKrw()).isEqualByComparingTo("4026000");
      assertThat(yearEnd.with().taxKrw()).isEqualByComparingTo("2376000");
      // 수수료 · 슬리피지가 없어 덜 낸 세금만큼 더 남음
      assertThat(yearEnd.with().amountKrw()).isEqualByComparingTo(held.getSellToday().amountKrw());
      assertThat(yearEnd.gainKrw()).isEqualByComparingTo("1650000");
      assertThat(held.getTransactions()).extracting(com.muscat.backtest.domain.model.StrategyTransaction::getTrigger)
        .doesNotContain("기간 끝 매도");
      assertThat(shortPeriod.getSellToday().yearEnd()).isNull();
      // 비교 실행 둘까지 일봉은 한 번만 받음
      verify(marketDataPort).getOHLCPriceRange(TEST_SYMBOL, "2021-01-10", "2024-01-31");
    }

    @Test
    @DisplayName("연말 정리 뒤 현금 배당은 연말 정리로 바뀐 주식 수로 받고, 이익 난 보유가 없는 해는 연말 정리하지 않는다")
    void cashDividendsAfterHarvest() {
      LocalDate bought = LocalDate.of(2021, 1, 15);
      LocalDate june = LocalDate.of(2021, 6, 1);
      LocalDate march = LocalDate.of(2022, 3, 1);
      LocalDate end = LocalDate.of(2023, 1, 31);
      given(marketDataPort.getFxRate(anyString())).willReturn(new FxRateDto(bought, new BigDecimal("1300")));
      stubRange(candle(bought, "100.00"), candle(june, "120.00"), candle(LocalDate.of(2021, 12, 28), "150.00"), candle(LocalDate.of(2021, 12, 29), "150.00"),
        candle(LocalDate.of(2021, 12, 30), "150.00"), candle(LocalDate.of(2021, 12, 31), "150.00"),
        candle(march, "140.00"), candle(LocalDate.of(2022, 12, 27), "90.00"), candle(LocalDate.of(2022, 12, 28), "90.00"), candle(LocalDate.of(2022, 12, 29), "90.00"),
        candle(LocalDate.of(2022, 12, 30), "90.00"), candle(end, "95.00"));
      given(marketDataPort.getDividendHistory(TEST_SYMBOL, "2021-01-15", "2023-01-31")).willReturn(List.of(
        new DividendDto(TEST_SYMBOL, june, june.plusDays(5), null, BigDecimal.ONE, "USD", "test"),
        new DividendDto(TEST_SYMBOL, march, march.plusDays(5), null, BigDecimal.ONE, "USD", "test")));

      SimulationResponse response = service.runSimulation(SimulationRequest.builder().dividendTaxRate(BigDecimal.ZERO).symbol(TEST_SYMBOL)
        .purchaseDate(bought).saleDate(end).investmentAmount(new BigDecimal("13000000"))
        .tradingFeeRate(new BigDecimal("0.01")).capitalGainsTax(true).yearEndHarvest(true).build(), false);

      // 2022년 12월은 90달러라 손실, 끝까지 보유라 기간 끝 매도 없음
      assertThat(response.getTransactions()).extracting(com.muscat.backtest.domain.model.StrategyTransaction::getTrigger)
        .containsExactly("공제 채우기 매도", "공제 채우기 재매수");
      // 6월은 처음 99주, 3월은 연말 정리 수수료로 줄어든 주식 수
      assertThat(response.getShares()).isLessThan(new BigDecimal("99"));
      assertThat(response.getTotalDividends())
        .isEqualByComparingTo(new BigDecimal("99").add(response.getShares()).setScale(2, java.math.RoundingMode.HALF_UP));
    }

    @Test
    @DisplayName("연말 정리를 켜면 매매 수수료에 연말 정리 매도 · 재매수 수수료를 더한다")
    void tradingFeeWithHarvest() {
      LocalDate bought = LocalDate.of(2021, 1, 15);
      LocalDate end = LocalDate.of(2022, 1, 31);
      given(marketDataPort.getFxRate(anyString())).willReturn(new FxRateDto(bought, new BigDecimal("1300")));
      stubRange(candle(bought, "100.00"), candle(LocalDate.of(2021, 12, 28), "150.00"), candle(LocalDate.of(2021, 12, 29), "150.00"),
        candle(LocalDate.of(2021, 12, 30), "150.00"), candle(LocalDate.of(2021, 12, 31), "150.00"), candle(end, "160.00"));
      SimulationRequest.SimulationRequestBuilder<?, ?> request = SimulationRequest.builder().dividendTaxRate(BigDecimal.ZERO).symbol(TEST_SYMBOL)
        .purchaseDate(bought).saleDate(end).investmentAmount(new BigDecimal("13000000"))
        .tradingFeeRate(new BigDecimal("0.01")).capitalGainsTax(true);

      SimulationResponse harvested = service.runSimulation(request.yearEndHarvest(true).build(), false);
      SimulationResponse held = service.runSimulation(request.yearEndHarvest(false).build(), false);

      // 처음 매수 수수료 + 2021년 12월 28일 공제 채우기 매도 · 재매수 수수료
      assertThat(harvested.getTransactions()).extracting(com.muscat.backtest.domain.model.StrategyTransaction::getTrigger)
        .containsExactly("공제 채우기 매도", "공제 채우기 재매수");
      assertThat(harvested.getTradingFee()).isEqualByComparingTo(held.getTradingFee()
        .add(harvested.getTransactions().get(0).getFee()).add(harvested.getTransactions().get(1).getFee()));
    }

    @Test
    @DisplayName("재투자를 켜고 기간 끝에 팔면 재투자로 늘어난 주식까지 팔고 그 주식의 원가는 재투자 날 환율로 센다")
    void reinvestThenSellAtEnd() {
      stubDividend();

      SimulationResponse response = service.runSimulation(SimulationRequest.builder().dividendTaxRate(BigDecimal.ZERO).symbol(TEST_SYMBOL)
        .purchaseDate(purchaseDate).saleDate(saleDate).investmentAmount(new BigDecimal("1300000"))
        .reinvestDividends(true).periodEnd(PeriodEnd.SELL_AT_END).capitalGainsTax(true).build(), false);

      // 10주 + 배당 10달러로 0.1주, 10.1주 × 150달러 × 판 날 1350원 - (130만원 + 10달러 × 1350원)
      assertThat(response.getRemainingCash()).isEqualByComparingTo("1515.00");
      assertThat(response.getCapitalGainsTax().years()).singleElement()
        .satisfies(year -> assertThat(year.realizedGainKrw()).isEqualByComparingTo("731750"));
    }

    @Test
    @DisplayName("원화 · 달러 지표를 따로 내고, 환율이 오른 날은 원화 낙폭이 더 작다")
    void metricsPerCurrency() {
      stubSwing();

      SimulationResponse response = service.runSimulation(request(false, "0"), false);

      // 달러 1200 → 600 은 -50%, 원화 156만 → 84만 은 -46.15%
      assertThat(response.getMetricsUsd().mdd()).isEqualByComparingTo("-50.00");
      assertThat(response.getMetricsKrw().mdd()).isEqualByComparingTo("-46.15");
      assertThat(response.getMetricsKrw().mddPeakDate()).isEqualTo(march);
      assertThat(response.getMetricsKrw().mddTroughDate()).isEqualTo(april);
      assertThat(response.getMetricsKrw().mddRecoveryDate()).isEqualTo(saleDate);
      // 1년이 안 되어 연평균 수익률은 없음
      assertThat(response.getMetricsKrw().cagr()).isNull();
      assertThat(response.getMetricsKrw().volatility()).isNotNull();
      // 4월의 날마다 낙폭
      DailyValue aprilValue = response.getDailyValues().get(2);
      assertThat(aprilValue.drawdownUsd()).isEqualByComparingTo("-50.00");
      assertThat(aprilValue.drawdownKrw()).isEqualByComparingTo("-46.15");
    }

    @Test
    @DisplayName("배당을 다시 사면 지급일부터 늘어난 주식 수로 센다")
    void reinvestedSharesFromPayDate() {
      stubDividend();

      SimulationResponse response = service.runSimulation(request(true, "0"), false);

      // 10주에 1달러 → 0.1주, 배당락일은 아직 10주 × 100달러, 지급일은 10.1주 × 100달러
      assertThat(valueUsdOn(response, purchaseDate)).isEqualByComparingTo("1000");
      assertThat(valueUsdOn(response, exDate)).isEqualByComparingTo("1000");
      assertThat(valueUsdOn(response, exDate.plusDays(5))).isEqualByComparingTo("1010");
    }

    @Test
    @DisplayName("재투자를 끄면 세후 배당이 배당락일부터 현금으로 더해진다")
    void cashDividendFromExDate() {
      stubDividend();

      SimulationResponse response = service.runSimulation(request(false, "0.15"), false);

      // 10주 × 100달러 + 배당 10달러의 세후 8.5달러
      assertThat(valueUsdOn(response, purchaseDate)).isEqualByComparingTo("1000");
      assertThat(valueUsdOn(response, exDate)).isEqualByComparingTo("1008.50");
    }

    @Test
    @DisplayName("기간 환율 기록이 없으면 최적 시점은 기본 환율로 내고 일별 원화 값은 매수 · 평가일 환율을 날짜 비례로 잇는다")
    void bulkFxEmpty() {
      stubRange(candle(purchaseDate, "100.00"), candle(march, "120.00"), candle(saleDate, "150.00"));
      given(marketDataPort.getFxRate("2024-06-14")).willReturn(new FxRateDto(saleDate, new BigDecimal("1400")));
      given(marketDataPort.getBulkFxRates(anyList())).willReturn(Map.of());

      SimulationResponse response = service.runSimulation(request(false, "0"), false);

      // 기본 환율 하나로 100달러에 사서 150달러에 팜
      assertThat(response.getOptimalBuyDate()).isEqualTo(purchaseDate);
      assertThat(response.getOptimalSellDate()).isEqualTo(saleDate);
      // 1200달러 × (1300 + 100 × 46/151)
      assertThat(response.getDailyValues().get(1).valueKrw()).isEqualByComparingTo("1596556");
    }

    @Test
    @DisplayName("기간 환율 조회가 예외를 내도 일별 원화 값은 매수 · 평가일 환율을 날짜 비례로 잇는다")
    void bulkFxException() {
      stubRange(candle(purchaseDate, "100.00"), candle(march, "120.00"), candle(saleDate, "150.00"));
      given(marketDataPort.getFxRate("2024-06-14")).willReturn(new FxRateDto(saleDate, new BigDecimal("1400")));
      given(marketDataPort.getBulkFxRates(anyList())).willThrow(new RuntimeException("market-data down"));

      SimulationResponse response = service.runSimulation(request(false, "0"), false);

      assertThat(response.getOptimalBuyDate()).isNull();
      assertThat(response.getDailyValues().get(1).valueKrw()).isEqualByComparingTo("1596556");
    }

    @Test
    @DisplayName("매수 환율이 기본값이어도 원화 연평균 수익률은 투자 원금을 기준으로 낸다")
    void defaultedPurchaseFxCagr() {
      // 130만원을 기본 1350 으로 962.96달러, 주가는 내내 100달러, 환율 기록은 3월 1일(1100)부터
      LocalDate laterSale = LocalDate.of(2025, 6, 16);
      stubRange(candle(purchaseDate, "100.00"), candle(march, "100.00"), candle(laterSale, "100.00"));
      given(marketDataPort.getFxRate("2024-01-15"))
        .willReturn(new FxRateDto(purchaseDate, new BigDecimal("1350"), true));
      given(marketDataPort.getFxRate("2025-06-16")).willReturn(new FxRateDto(laterSale, new BigDecimal("1100")));
      given(marketDataPort.getBulkFxRates(anyList())).willReturn(Map.of(
        "2024-03-01", new BigDecimal("1100"), "2025-06-16", new BigDecimal("1100")));
      SimulationRequest longer = SimulationRequest.builder().dividendTaxRate(BigDecimal.ZERO).symbol(TEST_SYMBOL).purchaseDate(purchaseDate)
        .saleDate(laterSale).investmentAmount(new BigDecimal("1300000")).reinvestDividends(false)
        .dividendTaxRate(BigDecimal.ZERO).build();

      SimulationResponse response = service.runSimulation(longer, false);

      // 518일에 1,059,256 / 1,300,000
      assertThat(response.getMetricsKrw().cagr()).isEqualByComparingTo("-13.45");
      assertThat(response.getMetricsKrw().mdd()).isEqualByComparingTo("0.00");
    }

    @Test
    @DisplayName("수동 환율이면 일별 원화 값은 매수 환율에서 평가일 환율까지 날짜에 비례해 잇는다")
    void manualFxInterpolated() {
      // 주가는 내내 100달러, 시장 환율 1450 은 쓰지 않음
      stubRange(candle(purchaseDate, "100.00"), candle(march, "100.00"), candle(saleDate, "100.00"));
      given(marketDataPort.getBulkFxRates(anyList())).willReturn(Map.of(
        "2024-01-15", new BigDecimal("1450"), "2024-03-01", new BigDecimal("1450"), "2024-06-14", new BigDecimal("1450")));
      SimulationRequest manual = SimulationRequest.builder().dividendTaxRate(BigDecimal.ZERO).symbol(TEST_SYMBOL).purchaseDate(purchaseDate)
        .saleDate(saleDate).investmentAmount(new BigDecimal("1300000")).purchaseFxRate(new BigDecimal("1300"))
        .currentFxRate(new BigDecimal("1400")).build();

      SimulationResponse response = service.runSimulation(manual, false);

      // 1월 15일 ~ 6월 14일 151일 중 46일 → 1300 + 100 × 46/151 = 1330.46
      assertThat(response.getDailyValues().get(1).valueKrw()).isEqualByComparingTo("1330464");
      // 환율이 고르게 올라 원화 낙폭 없음
      assertThat(response.getMetricsKrw().mdd()).isEqualByComparingTo("0.00");
      assertThat(response.getMetricsKrw().mddPeakDate()).isNull();
    }

    @Test
    @DisplayName("환율 기록이 시작되기 전 날은 첫 기록 환율로 세어 원화 낙폭이 없다")
    void fxBeforeFirstRecord() {
      // 주가는 내내 100달러, 환율 기록은 3월 1일(1100)부터라 매수 환율은 기본 1350
      stubRange(candle(purchaseDate, "100.00"), candle(march, "100.00"), candle(saleDate, "100.00"));
      given(marketDataPort.getFxRate("2024-01-15"))
        .willReturn(new FxRateDto(purchaseDate, new BigDecimal("1350"), true));
      given(marketDataPort.getFxRate("2024-06-14")).willReturn(new FxRateDto(saleDate, new BigDecimal("1100")));
      given(marketDataPort.getBulkFxRates(anyList())).willReturn(Map.of(
        "2024-03-01", new BigDecimal("1100"), "2024-06-14", new BigDecimal("1100")));

      SimulationResponse response = service.runSimulation(request(false, "0"), false);

      assertThat(response.getMetricsKrw().mdd()).isEqualByComparingTo("0.00");
      assertThat(response.getDailyValues().getFirst().drawdownKrw()).isEqualByComparingTo("0");
      assertThat(response.getDailyValues().get(1).drawdownKrw()).isEqualByComparingTo("0");
    }

    @Test
    @DisplayName("기간 일봉을 못 받으면 지표를 내지 않는다")
    void noCandlesNoMetrics() {
      stubRange();
      given(marketDataPort.getOHLCPrice(TEST_SYMBOL, "2024-01-15"))
        .willReturn(candle(purchaseDate, "100.00"));
      given(marketDataPort.getOHLCPrice(TEST_SYMBOL, "2024-06-14"))
        .willReturn(candle(saleDate, "150.00"));

      SimulationResponse response = service.runSimulation(request(false, "0"), false);

      assertThat(response.getDailyValues()).hasSize(1);
      assertThat(response.getMetricsKrw().mdd()).isNull();
      assertThat(response.getMetricsUsd().volatility()).isNull();
    }

    @Test
    @DisplayName("종가가 0 인 일봉은 일별 가치에서 뺀다")
    void skipsUnusableCandle() {
      stubRange(candle(purchaseDate, "100.00"), candle(march, "0.00"), candle(saleDate, "150.00"));

      SimulationResponse response = service.runSimulation(request(false, "0"), false);

      assertThat(response.getDailyValues()).extracting(DailyValue::date).containsExactly(purchaseDate, saleDate);
    }
  }

  @Nested
  @DisplayName("매수일별 수익률")
  class PurchaseDayReturnTests {

    private final LocalDate purchaseDate = LocalDate.of(2024, 1, 15);
    private final LocalDate march = LocalDate.of(2024, 3, 15);
    private final LocalDate exDate = LocalDate.of(2024, 4, 10);
    private final LocalDate may = LocalDate.of(2024, 5, 10);
    private final LocalDate saleDate = LocalDate.of(2024, 6, 14);
    private TradingSimulationServiceImpl service;

    @BeforeEach
    void setUpService() {
      service = new TradingSimulationServiceImpl(marketDataPort, new ResponseMapper(), backtestHistoryRecorder, Clock.systemDefaultZone());
      // 산 날 1300 · 평가일 1350, 그 사이 날은 기간 환율 1350(setUp), 테스트마다 바꿔 쓰는 준비라 lenient
      lenient().when(marketDataPort.getOHLCPriceRange(eq(TEST_SYMBOL), anyString(), anyString()))
        .thenReturn(List.of(
          createOHLCPrice(TEST_SYMBOL, purchaseDate, new BigDecimal("100.00"), true),
          createOHLCPrice(TEST_SYMBOL, march, new BigDecimal("80.00"), true),
          createOHLCPrice(TEST_SYMBOL, exDate, new BigDecimal("110.00"), true),
          createOHLCPrice(TEST_SYMBOL, may, new BigDecimal("120.00"), true),
          createOHLCPrice(TEST_SYMBOL, saleDate, new BigDecimal("150.00"), true)));
      lenient().when(marketDataPort.getFxRate("2024-01-15")).thenReturn(new FxRateDto(purchaseDate, new BigDecimal("1300")));
      lenient().when(marketDataPort.getFxRate("2024-06-14")).thenReturn(new FxRateDto(saleDate, new BigDecimal("1350")));
      lenient().when(marketDataPort.getDividendHistory(TEST_SYMBOL, "2024-01-15", "2024-06-14"))
        .thenReturn(List.of(new DividendDto(TEST_SYMBOL, exDate, exDate.plusDays(5), null, new BigDecimal("1.00"), "USD", "test")));
    }

    private SimulationResponse run(String feeRate, boolean reinvest, String taxRate) {
      return service.runSimulation(SimulationRequest.builder().dividendTaxRate(BigDecimal.ZERO)
        .symbol(TEST_SYMBOL).purchaseDate(purchaseDate).saleDate(saleDate)
        .investmentAmount(new BigDecimal("1350000"))
        .tradingFeeRate(new BigDecimal(feeRate)).reinvestDividends(reinvest).dividendTaxRate(new BigDecimal(taxRate))
        .build());
    }

    @ParameterizedTest(name = "수수료 {0} · 재투자 {1} · 원천징수 {2}")
    @CsvSource({"0, false, 0", "0.0025, false, 0.15", "0.0025, true, 0.15"})
    @DisplayName("산 날의 점은 위 총 수익률과 같고, 평가일 전 거래일마다 하나씩이다")
    void firstPointMatchesTotalReturn(String feeRate, boolean reinvest, String taxRate) {
      SimulationResponse response = run(feeRate, reinvest, taxRate);

      assertThat(response.getPurchaseDayReturns()).extracting(PurchaseDayReturn::date)
        .containsExactly(purchaseDate, march, exDate, may);
      assertThat(response.getPurchaseDayReturns().getFirst().returnPercent())
        .isEqualByComparingTo(response.getTotalReturnPercent());
    }

    @Test
    @DisplayName("환율 기록 전 날에 산 점은 모두 기본 환율로 계산하고, 그 환율로 재투자한 날을 응답에 싣는다")
    void beforeFirstFxRecord() {
      given(marketDataPort.defaultFxRate()).willReturn(new BigDecimal("1300"));
      given(marketDataPort.getBulkFxRates(anyList())).willReturn(Map.of("2024-06-14", new BigDecimal("1350")));
      given(marketDataPort.getFxRate("2024-01-15")).willReturn(new FxRateDto(purchaseDate, new BigDecimal("1300"), true));

      SimulationResponse response = run("0", true, "0");

      // 1,350 / 1,300 만큼만 원화 수익률이 높음
      for (PurchaseDayReturn point : response.getPurchaseDayReturns()) {
        double fx = (100 + point.returnPercent().doubleValue()) / (100 + point.returnPercentUsd().doubleValue());
        assertThat(fx).as("%s", point.date()).isCloseTo(1350.0 / 1300, org.assertj.core.data.Offset.offset(0.001));
      }
      assertThat(response.getDefaultFxDates()).containsExactly(purchaseDate, may);
    }

    @Test
    @DisplayName("슬리피지가 있어도 산 날의 점은 위 총 수익률과 같다")
    void firstPointMatchesWithSlippage() {
      SimulationResponse response = service.runSimulation(SimulationRequest.builder().symbol(TEST_SYMBOL)
        .purchaseDate(purchaseDate).saleDate(saleDate).investmentAmount(new BigDecimal("1350000"))
        .slippageRate(new BigDecimal("0.01")).build());

      assertThat(response.getPurchasePrice()).isEqualByComparingTo("101");
      assertThat(response.getPurchaseDayReturns().getFirst().returnPercent())
        .isEqualByComparingTo(response.getTotalReturnPercent());
    }

    private SimulationResponse runShares(int shares, String feeRate) {
      return service.runSimulation(SimulationRequest.builder().dividendTaxRate(BigDecimal.ZERO)
        .symbol(TEST_SYMBOL).purchaseDate(purchaseDate).saleDate(saleDate)
        .sharesPerPurchase(shares)
        .tradingFeeRate(new BigDecimal(feeRate)).reinvestDividends(false).dividendTaxRate(BigDecimal.ZERO)
        .build());
    }

    @Test
    @DisplayName("주식 수로 사면 그 주식 수를 사고 종가 × 주식 수 + 수수료를 산 날 환율로 바꾼 값이 투자금이며 남은 현금이 없다")
    void sharesSetInvestment() {
      SimulationResponse response = runShares(10, "0.01");

      // 100 × 10주 = 1,000달러 + 수수료 10달러 × 1300 = 1,313,000 원
      assertThat(response.getShares()).isEqualByComparingTo("10");
      assertThat(response.getTradingFee()).isEqualByComparingTo("10.00");
      assertThat(response.getRemainingCash()).isEqualByComparingTo("0");
      assertThat(response.getInvestmentAmount()).isEqualByComparingTo("1313000");
      // 10주 × 150 × 1350 + 배당 10달러 × 1350 = 2,038,500 원
      assertThat(response.getTotalAssetKrw()).isEqualByComparingTo("2038500");
      assertThat(response.getTotalReturnKrw()).isEqualByComparingTo("725500");
      assertThat(response.getTotalReturnPercent()).isEqualByComparingTo("55.26");
      assertThat(response.getPurchaseDayReturns().getFirst().returnPercent())
        .isEqualByComparingTo(response.getTotalReturnPercent());
    }

    @Test
    @DisplayName("주식 수로 사면 매수일별 수익률도 각 매수일 종가로 같은 주식 수를 산 값이다")
    void sharesPurchaseDayReturns() {
      SimulationResponse response = runShares(10, "0.01");

      // 3월 15일 80 × 10주 = 800달러 + 수수료 8달러 → 평가일 1,500달러 + 배당 10달러
      PurchaseDayReturn march15 = response.getPurchaseDayReturns().get(1);
      assertThat(march15.returnPercent()).isEqualByComparingTo("86.88");
      assertThat(march15.returnPercentUsd()).isEqualByComparingTo("86.88");
    }

    @Test
    @DisplayName("배당락일 이후에 산 날은 배당이 없어 주가 · 환율만으로 센다")
    void afterExDateNoDividend() {
      SimulationResponse response = run("0", false, "0");

      // 5월 10일 1,000달러로 120 에 사서 평가일 150 · 환율은 내내 1350
      PurchaseDayReturn may10 = response.getPurchaseDayReturns().get(3);
      assertThat(may10.returnPercent()).isEqualByComparingTo("25.00");
      assertThat(may10.returnPercentUsd()).isEqualByComparingTo("25.00");
    }

    @Test
    @DisplayName("배당락일 전에 산 날은 그 배당까지 더해 산 날마다 다른 값이다")
    void beforeExDateGetsDividend() {
      SimulationResponse response = run("0", false, "0");

      // 3월 15일 1,000달러로 80 에 12.5주 → 150 에 1,875달러 + 배당 12.5달러
      PurchaseDayReturn march15 = response.getPurchaseDayReturns().get(1);
      assertThat(march15.returnPercentUsd()).isEqualByComparingTo("88.75");
    }

    // 5월 10일만 기간 환율을 바꾼 기록(나머지 날은 1350)
    private void stubMayFx(String rate) {
      given(marketDataPort.getBulkFxRates(anyList())).willAnswer(invocation -> {
        List<String> dates = invocation.getArgument(0);
        return dates.stream().distinct().collect(Collectors.toMap(date -> date,
          date -> date.equals(may.toString()) ? new BigDecimal(rate) : new BigDecimal("1350")));
      });
    }

    private SimulationResponse runWithFx(String purchaseFx, String currentFx) {
      return service.runSimulation(SimulationRequest.builder().dividendTaxRate(BigDecimal.ZERO)
        .symbol(TEST_SYMBOL).purchaseDate(purchaseDate).saleDate(saleDate)
        .investmentAmount(new BigDecimal("1350000"))
        .tradingFeeRate(BigDecimal.ZERO).reinvestDividends(false).dividendTaxRate(BigDecimal.ZERO)
        .purchaseFxRate(purchaseFx == null ? null : new BigDecimal(purchaseFx))
        .currentFxRate(currentFx == null ? null : new BigDecimal(currentFx))
        .build());
    }

    @Test
    @DisplayName("산 날이 아닌 날은 당일 시장 환율로 산다")
    void otherDayUsesMarketFx() {
      stubMayFx("1250");

      // 5월 10일 1,350,000 원 ÷ 1250 = 1,080달러로 9주 → 평가일 150 · 1350 에 1,822,500 원
      PurchaseDayReturn may10 = runWithFx(null, null).getPurchaseDayReturns().get(3);
      assertThat(may10.returnPercent()).isEqualByComparingTo("35.00");
      assertThat(may10.returnPercentUsd()).isEqualByComparingTo("25.00");
    }

    @Test
    @DisplayName("현재 환율만 넣어도 산 날이 아닌 날은 당일 시장 환율로 산다")
    void currentFxOnlyStillUsesMarketPurchaseFx() {
      stubMayFx("1250");

      // 9주 × 150 × 넣은 평가일 환율 1500 = 2,025,000 원
      assertThat(runWithFx(null, "1500").getPurchaseDayReturns().get(3).returnPercent()).isEqualByComparingTo("50.00");
    }

    @Test
    @DisplayName("매수 환율을 넣으면 산 날이 아닌 날도 그 환율로 산다")
    void manualPurchaseFxForEveryDay() {
      // 넣은 1250 으로 1,080달러 · 9주(시장 1350 이면 1,000달러 · 8.33주)
      assertThat(runWithFx("1250", null).getPurchaseDayReturns().get(3).returnPercent()).isEqualByComparingTo("35.00");
    }

    @Test
    @DisplayName("기간 환율을 못 받으면 매수일별 수익률만 비고 결과는 그대로 낸다")
    void bulkFxFailureLeavesPurchaseDaysEmpty() {
      given(marketDataPort.getBulkFxRates(anyList())).willThrow(new IllegalStateException("fx down"));

      SimulationResponse response = runWithFx(null, null);

      assertThat(response.getPurchaseDayReturns()).isEmpty();
      assertThat(response.getTotalReturnPercent()).isNotNull();
    }

    @Test
    @DisplayName("매수일별 계산이 실패해도 결과는 그대로 내고 매수일별 수익률만 빈다")
    void purchaseDayFailureLeavesItEmpty() {
      // 현재 환율을 넣으면 일별 가치는 보간 환율이라 그대로, 5월 10일 시장 환율 0 은 매수일별 계산만 막음
      stubMayFx("0");

      SimulationResponse response = runWithFx(null, "1350");

      assertThat(response.getPurchaseDayReturns()).isEmpty();
      assertThat(response.getTotalReturnPercent()).isNotNull();
    }

    @Test
    @DisplayName("재투자면 배당락일 전에 산 날은 그 배당을 지급일 뒤 첫 거래일 주가로 더 사고, 뒤에 산 날은 그대로다")
    void reinvestOtherDays() {
      SimulationResponse response = run("0", true, "0");

      // 3월 15일 12.5주 + 배당 12.5달러 ÷ 120 = 0.10416667주 → 12.60416667주 × 150
      assertThat(response.getPurchaseDayReturns().get(1).returnPercentUsd()).isEqualByComparingTo("89.06");
      assertThat(response.getPurchaseDayReturns().get(3).returnPercentUsd()).isEqualByComparingTo("25.00");
    }

    @Test
    @DisplayName("이력을 남기지 않는 실행은 총 수익률만 같게 내고 매수일별 수익률은 비운다")
    void withoutHistoryLeavesPurchaseDaysEmpty() {
      SimulationRequest request = SimulationRequest.builder().symbol(TEST_SYMBOL).purchaseDate(purchaseDate)
        .saleDate(saleDate).investmentAmount(new BigDecimal("1350000")).build();

      SimulationResponse response = service.runSimulation(request, false);

      assertThat(response.getPurchaseDayReturns()).isEmpty();
      assertThat(response.getTotalReturnPercent())
        .isEqualByComparingTo(service.runSimulation(request).getTotalReturnPercent());
    }

    @Test
    @DisplayName("쓸 수 없는 일봉의 날짜는 매수일별 수익률에서 뺀다")
    void skipsUnusableCandle() {
      LocalDate february = LocalDate.of(2024, 2, 15);
      given(marketDataPort.getOHLCPriceRange(eq(TEST_SYMBOL), anyString(), anyString()))
        .willReturn(List.of(
          createOHLCPrice(TEST_SYMBOL, purchaseDate, new BigDecimal("100.00"), true),
          createOHLCPrice(TEST_SYMBOL, february, new BigDecimal("90.00"), false),
          createOHLCPrice(TEST_SYMBOL, may, new BigDecimal("120.00"), true),
          createOHLCPrice(TEST_SYMBOL, saleDate, new BigDecimal("150.00"), true)));

      assertThat(run("0", false, "0").getPurchaseDayReturns()).extracting(PurchaseDayReturn::date)
        .containsExactly(purchaseDate, may);
    }
  }
}
