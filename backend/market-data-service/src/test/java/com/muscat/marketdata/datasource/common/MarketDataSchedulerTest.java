package com.muscat.marketdata.datasource.common;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import com.muscat.marketdata.datasource.common.MarketDataProvider.CandleSource;
import com.muscat.marketdata.domain.entity.Asset;
import com.muscat.marketdata.domain.entity.FxRate;
import com.muscat.marketdata.domain.port.AssetEventPort;
import com.muscat.marketdata.domain.repository.AssetRepository;
import com.muscat.marketdata.domain.repository.FxRateRepository;
import com.muscat.marketdata.domain.service.support.TaskRuns;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.stream.IntStream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.test.util.ReflectionTestUtils;

// 초기 수집(캔들 있는 종목이 95% 미만) 중에는 캔들 · 시총 갱신 건너뜀(환율은 항상)
@DisplayName("수집 스케줄러")
class MarketDataSchedulerTest {

  private final AssetRepository assetRepository = mock(AssetRepository.class);
  private final FxRateRepository fxRateRepository = mock(FxRateRepository.class);
  private final AssetEventPort producer = mock(AssetEventPort.class);
  private final CandleSource candleSource = mock(CandleSource.class);
  private final MarketCapUpdater marketCapService = mock(MarketCapUpdater.class);
  private final FxDataCollector fxDataCollector = mock(FxDataCollector.class);
  private final SimpleMeterRegistry registry = new SimpleMeterRegistry();
  private final MarketDataScheduler scheduler = new MarketDataScheduler(assetRepository, fxRateRepository, producer,
    candleSource, marketCapService, fxDataCollector, new InitialCollectionCheck(assetRepository),
    new TaskRuns(registry, mock(JdbcTemplate.class)), Clock.systemDefaultZone());

  private double lastSuccess(String task) {
    return registry.get("marketdata.task.last.success").tag("task", task).gauge().value();
  }

  {
    ReflectionTestUtils.setField(scheduler, "candleLookbackDays", 30);
    given(candleSource.coversIndexes()).willReturn(true);
  }

  private void collected(long total, long withCandles) {
    given(assetRepository.countByAssetTypeNot(Asset.INDEX_TYPE)).willReturn(total);
    given(assetRepository.countWithCandles()).willReturn(withCandles);
  }

  @Test
  @DisplayName("캔들 있는 종목이 95% 미만이면 캔들 · 시총 갱신을 건너뛴다")
  void skipsDuringInitialCollection() {
    collected(100, 94);

    scheduler.updateCandles();
    scheduler.updateMarketCaps();

    verify(assetRepository, never()).findByActiveTrue();
    verify(marketCapService, never()).updateAll(any());
  }

  @Test
  @DisplayName("캔들 갱신은 활성 종목마다 최근 기간 수집을 배당까지 발행하고, 한 종목이 실패해도 다음으로 간다")
  void publishesCandleCollection() {
    collected(100, 95);
    Asset fail = Asset.builder().symbol("FAIL").build();
    Asset aapl = Asset.builder().symbol("AAPL").latestDate(LocalDate.of(2026, 9, 10)).build();
    given(assetRepository.findByActiveTrue()).willReturn(List.of(fail, aapl));
    willThrow(new IllegalStateException("broker down")).given(producer).publishAssetCreated(eq(fail), anyBoolean(), any(), any(), anyBoolean());
    LocalDate today = LocalDate.now(ZoneId.of("America/New_York"));

    scheduler.updateCandles();

    verify(producer).publishAssetCreated(aapl, true, today.minusDays(30), today, true);
    assertThat(lastSuccess(TaskRuns.CANDLE_PUBLISH)).isPositive();
  }

  @Test
  @DisplayName("일봉이 하나도 없는 종목은 최근 기간이 아니라 전 기간을 받는다")
  void fullHistoryWhenNoCandles() {
    collected(100, 95);
    Asset newco = Asset.builder().symbol("NEWCO").build();
    given(assetRepository.findByActiveTrue()).willReturn(List.of(newco));

    scheduler.updateCandles();

    verify(producer).publishAssetCreated(newco, true, LocalDate.of(1970, 1, 1),
      LocalDate.now(ZoneId.of("America/New_York")), true);
  }

  @Test
  @DisplayName("발행이 세 번 연달아 실패하면 캔들 갱신을 멈추고 발행한 기록도 남기지 않는다")
  void stopsWhenPublishKeepsFailing() {
    collected(100, 95);
    given(assetRepository.findByActiveTrue())
      .willReturn(IntStream.range(0, 10).mapToObj(i -> Asset.builder().symbol("S" + i).build()).toList());
    willThrow(new IllegalStateException("broker down")).given(producer).publishAssetCreated(any(), anyBoolean(), any(), any(), anyBoolean());

    scheduler.updateCandles();

    verify(producer, times(3)).publishAssetCreated(any(), anyBoolean(), any(), any(), anyBoolean());
    assertThat(registry.find("marketdata.task.last.success").tag("task", TaskRuns.CANDLE_PUBLISH).gauge()).isNull();
  }

  @Test
  @DisplayName("지수 표기를 모르는 공급원이면 캔들 갱신에서 지수를 뺀다")
  void candlesSkipIndexWhenSourceCannot() {
    collected(100, 95);
    given(candleSource.coversIndexes()).willReturn(false);
    Asset aapl = Asset.builder().symbol("AAPL").latestDate(LocalDate.of(2026, 9, 10)).build();
    given(assetRepository.findByActiveTrueAndAssetTypeNot(Asset.INDEX_TYPE)).willReturn(List.of(aapl));
    LocalDate today = LocalDate.now(ZoneId.of("America/New_York"));

    scheduler.updateCandles();

    verify(producer).publishAssetCreated(aapl, true, today.minusDays(30), today, true);
    verify(assetRepository, never()).findByActiveTrue();
  }

  @Test
  @DisplayName("종목이 하나도 없거나 진행률 확인이 실패하면 갱신을 돌린다")
  void runsWhenNoAssetsOrCheckFails() {
    given(assetRepository.countByAssetTypeNot(Asset.INDEX_TYPE)).willReturn(0L).willThrow(new IllegalStateException("db down"));
    given(assetRepository.findByActiveTrueAndAssetTypeNot(Asset.INDEX_TYPE)).willReturn(List.of());

    scheduler.updateMarketCaps();
    scheduler.updateMarketCaps();

    verify(marketCapService, times(2)).updateAll(List.of());
  }

  @Test
  @DisplayName("시총 갱신은 지수를 뺀 활성 종목을 넘긴다")
  void marketCapsSkipIndex() {
    collected(100, 95);
    List<Asset> stocks = List.of(Asset.builder().symbol("AAPL").build());
    given(assetRepository.findByActiveTrueAndAssetTypeNot(Asset.INDEX_TYPE)).willReturn(stocks);

    scheduler.updateMarketCaps();

    verify(marketCapService).updateAll(stocks);
    verify(assetRepository, never()).findByActiveTrue();
  }

  @Test
  @DisplayName("환율은 오늘(서울) 값을 영업일 보정해 받아 저장하고, 못 받으면 저장하지 않는다")
  void updatesFxRate() {
    LocalDate today = LocalDate.now(ZoneId.of("Asia/Seoul"));
    FxRate rate = FxRate.builder().date(today).rate(new BigDecimal("1380")).build();
    given(fxDataCollector.collectSingleDate(today, true)).willReturn(Optional.of(rate), Optional.empty());

    scheduler.updateFxRates();
    scheduler.updateFxRates();

    verify(fxRateRepository).save(rate);
  }

  @Test
  @DisplayName("환율은 평일 11:10 에 받고 고시가 늦은 날에 대비해 15:00 에 한 번 더 받는다")
  void fxRunsTwiceADay() throws NoSuchMethodException {
    Scheduled[] runs = MarketDataScheduler.class.getMethod("updateFxRates").getAnnotationsByType(Scheduled.class);

    assertThat(runs).extracting(Scheduled::cron).containsExactly(
      "${yahoo.scheduler.fx.cron:0 10 11 * * MON-FRI}", "${yahoo.scheduler.fx.afternoon-cron:0 0 15 * * MON-FRI}");
  }

  @Test
  @DisplayName("환율을 저장해야 환율 작업의 마지막 성공 시각을 남긴다")
  void fxSuccessNeedsRate() {
    LocalDate today = LocalDate.now(ZoneId.of("Asia/Seoul"));
    FxRate rate = FxRate.builder().date(today).rate(new BigDecimal("1380")).build();
    given(fxDataCollector.collectSingleDate(today, true)).willReturn(Optional.empty(), Optional.of(rate));

    scheduler.updateFxRates();
    assertThat(lastSuccess(TaskRuns.FX)).isZero();
    scheduler.updateFxRates();
    assertThat(lastSuccess(TaskRuns.FX)).isPositive();
  }
}
