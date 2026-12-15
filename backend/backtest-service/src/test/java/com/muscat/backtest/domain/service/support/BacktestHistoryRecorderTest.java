package com.muscat.backtest.domain.service.support;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import com.muscat.backtest.common.enums.type.BacktestMode;
import com.muscat.backtest.common.enums.type.BacktestType;
import com.muscat.backtest.domain.dto.request.ConditionalStrategyRequest;
import com.muscat.backtest.domain.dto.request.DcaStrategyRequest;
import com.muscat.backtest.domain.dto.request.MaBandStrategyRequest;
import com.muscat.backtest.domain.dto.request.MaCrossStrategyRequest;
import com.muscat.backtest.domain.dto.request.PortfolioRequest;
import com.muscat.backtest.domain.dto.request.SimulationRequest;
import com.muscat.backtest.domain.dto.request.StrategyComparisonRequest;
import com.muscat.backtest.domain.dto.request.SymbolComparisonRequest;
import com.muscat.backtest.domain.entity.BacktestHistory;
import com.muscat.backtest.domain.repository.BacktestHistoryRepository;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

@ExtendWith(MockitoExtension.class)
@DisplayName("BacktestHistoryRecorder 이력 저장")
class BacktestHistoryRecorderTest {

  @Mock
  private BacktestHistoryRepository repository;

  private final ObjectMapper objectMapper = new ObjectMapper();

  private static SimulationRequest request(BigDecimal purchaseFx, BigDecimal currentFx) {
    return SimulationRequest.builder().symbol("AAPL").purchaseDate(LocalDate.of(2024, 1, 15))
      .investmentAmount(new BigDecimal("1000000")).purchaseFxRate(purchaseFx).currentFxRate(currentFx).build();
  }

  private BacktestHistory saved() {
    ArgumentCaptor<BacktestHistory> captor = ArgumentCaptor.forClass(BacktestHistory.class);
    verify(repository).save(captor.capture());
    return captor.getValue();
  }

  @Test
  @DisplayName("환율을 하나도 주지 않으면 auto 로, 요청은 JSON 으로 남긴다")
  void autoFx() {
    new BacktestHistoryRecorder(repository, objectMapper).saveBacktestHistory("user-1", BacktestType.COMPARISON, request(null, null), HistoryResult.NONE);

    BacktestHistory history = saved();
    assertThat(history.getUserId()).isEqualTo("user-1");
    assertThat(history.getBacktestType()).isEqualTo(BacktestType.COMPARISON);
    assertThat(history.getFxRateMode()).isEqualTo("auto");
    assertThat(history.getRequestParams()).contains("\"symbol\":\"AAPL\"");
  }

  @Test
  @DisplayName("이력 주인이 비어 있으면 저장하지 않는다")
  void noOwner() {
    BacktestHistoryRecorder utils = new BacktestHistoryRecorder(repository, objectMapper);

    utils.saveBacktestHistory(null, BacktestType.COMPARISON, request(null, null), HistoryResult.NONE);
    utils.saveBacktestHistory(" ", BacktestType.COMPARISON, request(null, null), HistoryResult.NONE);

    verify(repository, never()).save(any());
  }

  @Test
  @DisplayName("매수 환율이나 현재 환율 중 하나라도 주면 manual")
  void manualFx() {
    BacktestHistoryRecorder utils = new BacktestHistoryRecorder(repository, objectMapper);

    utils.saveBacktestHistory("user-1", BacktestType.COMPARISON, request(null, new BigDecimal("1350")), HistoryResult.NONE);

    assertThat(saved().getFxRateMode()).isEqualTo("manual");
  }

  @Test
  @DisplayName("요청을 JSON 으로 못 바꾸면 저장하지 않고 예외도 내지 않는다")
  void jsonFailure() throws JacksonException {
    ObjectMapper broken = mock(ObjectMapper.class);
    given(broken.writeValueAsString(any())).willThrow(new JacksonException("boom") {});

    assertThatCode(() -> new BacktestHistoryRecorder(repository, broken)
      .saveBacktestHistory("user-1", BacktestType.COMPARISON, request(null, null), HistoryResult.NONE)).doesNotThrowAnyException();
    verify(repository, never()).save(any());
  }

  @Test
  @DisplayName("환율 모드를 못 읽으면 auto 로 저장한다")
  void fxModeFailure() throws JacksonException {
    ObjectMapper broken = mock(ObjectMapper.class);
    given(broken.writeValueAsString(any())).willReturn("{}");
    given(broken.valueToTree(any())).willThrow(new IllegalArgumentException("tree"));

    new BacktestHistoryRecorder(repository, broken).saveBacktestHistory("user-1", BacktestType.COMPARISON, request(BigDecimal.ONE, null), HistoryResult.NONE);

    assertThat(saved().getFxRateMode()).isEqualTo("auto");
  }

  @Test
  @DisplayName("저장소가 실패해도 예외를 내지 않아 백테스트 결과에 영향이 없다")
  void repositoryFailure() {
    given(repository.save(any())).willThrow(new IllegalStateException("db down"));

    assertThatCode(() -> new BacktestHistoryRecorder(repository, objectMapper)
      .saveBacktestHistory("user-1", BacktestType.COMPARISON, request(null, null), HistoryResult.NONE)).doesNotThrowAnyException();
  }

  static Stream<Arguments> modes() {
    return Stream.of(
      Arguments.of(request(null, null), BacktestMode.SIMPLE),
      Arguments.of(DcaStrategyRequest.builder().build(), BacktestMode.DCA),
      Arguments.of(ConditionalStrategyRequest.builder().build(), BacktestMode.CONDITIONAL_PURCHASE),
      Arguments.of(MaCrossStrategyRequest.builder().build(), BacktestMode.MA_CROSS),
      Arguments.of(MaBandStrategyRequest.builder().build(), BacktestMode.MA_BAND),
      Arguments.of(PortfolioRequest.builder().build(), BacktestMode.PORTFOLIO),
      Arguments.of(new SymbolComparisonRequest(), BacktestMode.SYMBOL_COMPARISON),
      Arguments.of(new StrategyComparisonRequest(), BacktestMode.STRATEGY_COMPARISON));
  }

  @ParameterizedTest(name = "{1}")
  @MethodSource("modes")
  @DisplayName("요청 종류로 정한 백테스트 모드를 함께 남긴다")
  void savesMode(Object request, BacktestMode mode) {
    new BacktestHistoryRecorder(repository, objectMapper).saveBacktestHistory("user-1", BacktestType.STRATEGY_SIMULATION, request, HistoryResult.NONE);

    assertThat(saved().getBacktestMode()).isEqualTo(mode);
  }

  @Test
  @DisplayName("결과 요약 넷과 출처를 행에 싣고, 출처는 요청 JSON 에 넣지 않는다")
  void savesResultAndSource() {
    DcaStrategyRequest request = DcaStrategyRequest.builder().symbol("AAPL").source("recommend").build();

    new BacktestHistoryRecorder(repository, objectMapper).saveBacktestHistory("user-1", BacktestType.STRATEGY_SIMULATION,
      request, new HistoryResult(new BigDecimal("42.17"), new BigDecimal("14217000"), new BigDecimal("12.40"),
        new BigDecimal("-23.85")));

    BacktestHistory history = saved();
    assertThat(history.getTotalReturnPercent()).isEqualByComparingTo("42.17");
    assertThat(history.getFinalAssetKrw()).isEqualByComparingTo("14217000");
    assertThat(history.getCagr()).isEqualByComparingTo("12.40");
    assertThat(history.getMdd()).isEqualByComparingTo("-23.85");
    assertThat(history.getSource()).isEqualTo("recommend");
    assertThat(history.getRequestParams()).doesNotContain("source");
  }

  @Test
  @DisplayName("포트폴리오 · 비교 요청의 출처도 남기고, 직접 넣은 요청은 비운다")
  void sourceOfEveryRequest() {
    BacktestHistoryRecorder recorder = new BacktestHistoryRecorder(repository, objectMapper);
    StrategyComparisonRequest comparison = new StrategyComparisonRequest();
    comparison.setSource("recommend");

    recorder.saveBacktestHistory("user-1", BacktestType.STRATEGY_SIMULATION,
      PortfolioRequest.builder().source("recommend").build(), HistoryResult.NONE);
    recorder.saveBacktestHistory("user-1", BacktestType.COMPARISON, comparison, HistoryResult.NONE);
    recorder.saveBacktestHistory("user-1", BacktestType.COMPARISON, request(null, null), HistoryResult.NONE);

    ArgumentCaptor<BacktestHistory> captor = ArgumentCaptor.forClass(BacktestHistory.class);
    verify(repository, org.mockito.Mockito.times(3)).save(captor.capture());
    assertThat(captor.getAllValues()).extracting(BacktestHistory::getSource).containsExactly("recommend", "recommend", null);
  }
}
