package com.muscat.marketdata.domain.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import com.muscat.marketdata.common.enums.CandleSaveOutcome;
import com.muscat.marketdata.common.enums.InactiveReason;
import com.muscat.marketdata.common.exception.MarketDataException;
import com.muscat.marketdata.config.MarketDataProperties;
import com.muscat.marketdata.domain.entity.Asset;
import com.muscat.marketdata.domain.entity.Candle;
import com.muscat.marketdata.domain.model.CandleSave;
import com.muscat.marketdata.domain.repository.AssetRepository;
import com.muscat.marketdata.domain.repository.CandleRepository;
import com.muscat.marketdata.domain.service.CandleService;
import com.muscat.marketdata.domain.service.CandleUpdateService;
import com.muscat.marketdata.domain.service.DataCollectionService;
import com.muscat.messaging.event.AssetCreatedEvent;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.InOrder;
import org.springframework.data.domain.PageRequest;

// 종목 생성 이벤트 하나를 받아 캔들 · 배당 수집(실패하면 예외가 나서 ack 안 함)
@DisplayName("종목 하나 수집")
class DataCollectionServiceImplTest {

  private static final LocalDate FROM = LocalDate.of(2024, 1, 1);
  private static final LocalDate TO = LocalDate.of(2024, 3, 31);

  private final CandleUpdateService updateService = mock(CandleUpdateService.class);
  private final AssetRepository assetRepository = mock(AssetRepository.class);
  private final CandleRepository candleRepository = mock(CandleRepository.class);
  private final MarketDataProperties properties = new MarketDataProperties();
  private final CandleService candleService = mock(CandleService.class);
  private final DataCollectionService service =
    new DataCollectionServiceImpl(updateService, assetRepository, candleRepository, properties, candleService);

  private static AssetCreatedEvent event(boolean includeDividends) {
    return AssetCreatedEvent.builder().symbol("AAPL").fromDate(FROM).toDate(TO).collectData(true)
      .includeDividends(includeDividends).build();
  }

  @Test
  @DisplayName("배당을 넣으면 캔들 · 배당을, 빼면 캔들만 받는다")
  void collects() {
    given(updateService.saveCandles("AAPL", FROM, TO)).willReturn(CandleSave.saved(2));

    service.collect(event(true));
    service.collect(event(false));

    verify(updateService, times(2)).saveCandles("AAPL", FROM, TO);
    verify(updateService).saveDividends("AAPL", FROM, TO);
  }

  @ParameterizedTest
  @EnumSource(value = CandleSaveOutcome.class, names = "SAVED", mode = EnumSource.Mode.EXCLUDE)
  @DisplayName("전 기간 재수집을 요청했거나 캔들을 저장하지 못했으면 배당을 받지 않는다")
  void dividendsSkippedWithoutCandles(CandleSaveOutcome outcome) {
    given(updateService.saveCandles("AAPL", FROM, TO)).willReturn(CandleSave.notSaved(outcome));

    service.collect(event(true));

    verify(updateService, never()).saveDividends(any(), any(), any());
  }

  @ParameterizedTest
  @EnumSource(value = CandleSaveOutcome.class, names = {"SOURCE_FAILED", "STORE_FAILED"})
  @DisplayName("전 기간 받기가 실패하면 예외를 내 다시 시도하게 하고, 최근 기간은 다음 날 다시 받으므로 그대로 끝낸다")
  void fullHistoryFailureThrows(CandleSaveOutcome outcome) {
    LocalDate full = LocalDate.of(1970, 1, 1);
    given(updateService.saveCandles(any(), any(), any())).willReturn(CandleSave.notSaved(outcome));
    AssetCreatedEvent all = AssetCreatedEvent.builder().symbol("AAPL").fromDate(full).toDate(TO).collectData(true)
      .includeDividends(true).build();

    assertThatThrownBy(() -> service.collect(all)).isInstanceOf(MarketDataException.class);
    assertThatCode(() -> service.collect(event(true))).doesNotThrowAnyException();
  }

  @Test
  @DisplayName("지수는 배당을 넣어도 캔들만 받는다")
  void indexSkipsDividends() {
    AssetCreatedEvent index = AssetCreatedEvent.builder().symbol("^GSPC").assetType(Asset.INDEX_TYPE)
      .fromDate(FROM).toDate(TO).collectData(true).includeDividends(true).build();
    given(updateService.saveCandles("^GSPC", FROM, TO)).willReturn(CandleSave.saved(2));

    service.collect(index);

    verify(updateService).saveCandles("^GSPC", FROM, TO);
    verify(updateService, never()).saveDividends(any(), any(), any());
  }

  @Test
  @DisplayName("수집이 실패하면 그 예외가 그대로 난다")
  void failure() {
    given(updateService.saveCandles("AAPL", FROM, TO)).willThrow(new IllegalStateException("yahoo down"));

    assertThatThrownBy(() -> service.collect(event(false))).isInstanceOf(IllegalStateException.class).hasMessage("yahoo down");
  }

  private static Asset asset(String type) {
    return Asset.builder().symbol("AAPL").name("AAPL").country("US").currency("USD").assetType(type).build();
  }

  private static List<Candle> candles(long volume) {
    return List.of(Candle.builder().symbol("AAPL").volume(volume).build(), Candle.builder().symbol("AAPL").volume(volume).build());
  }

  @Test
  @DisplayName("캔들을 처음 받은 ETF 의 최근 평균 거래량이 기준 아래면 비활성으로 돌리고, 돌린 뒤에 배당수익률 순서 캐시를 비운다")
  void thinEtfDeactivated() {
    Asset etf = asset("ETF");
    given(candleRepository.findFirstBySymbolOrderByDateDesc("AAPL")).willReturn(Optional.empty());
    given(updateService.saveCandles("AAPL", FROM, TO)).willReturn(CandleSave.saved(2));
    given(assetRepository.findById("AAPL")).willReturn(Optional.of(etf));
    given(candleRepository.findBySymbolOrderByDateDesc("AAPL", PageRequest.of(0, 20))).willReturn(candles(100L));

    service.collect(event(false));

    assertThat(etf.getActive()).isFalse();
    assertThat(etf.getInactiveReason()).isEqualTo(InactiveReason.LOW_VOLUME);
    InOrder order = inOrder(assetRepository, candleService);
    order.verify(assetRepository).save(etf);
    order.verify(candleService).evictDividendYieldOrder();
  }

  @Test
  @DisplayName("기준 위 ETF 와 주식은 그대로 둔다")
  void activeEtfAndStockKept() {
    Asset etf = asset("ETF");
    Asset stock = asset("EQUITY");
    given(updateService.saveCandles("AAPL", FROM, TO)).willReturn(CandleSave.saved(2));
    given(assetRepository.findById("AAPL")).willReturn(Optional.of(etf)).willReturn(Optional.of(stock));
    given(candleRepository.findBySymbolOrderByDateDesc("AAPL", PageRequest.of(0, 20))).willReturn(candles(50_000L)).willReturn(candles(100L));

    service.collect(event(false));
    service.collect(event(false));

    assertThat(etf.getActive()).isTrue();
    assertThat(stock.getActive()).isTrue();
    verify(assetRepository, never()).save(any());
  }

  @Test
  @DisplayName("캔들이 이미 있는 ETF 는 갱신 수집에서 거래량이 적어도 그대로 둔다")
  void refreshKeepsThinEtf() {
    Asset etf = asset("ETF");
    given(candleRepository.findFirstBySymbolOrderByDateDesc("AAPL"))
      .willReturn(Optional.of(Candle.builder().symbol("AAPL").volume(100L).build()));
    given(updateService.saveCandles("AAPL", FROM, TO)).willReturn(CandleSave.saved(2));
    given(assetRepository.findById("AAPL")).willReturn(Optional.of(etf));
    given(candleRepository.findBySymbolOrderByDateDesc("AAPL", PageRequest.of(0, 20))).willReturn(candles(100L));

    service.collect(event(false));

    assertThat(etf.getActive()).isTrue();
    verify(assetRepository, never()).save(any());
  }

  @Test
  @DisplayName("거래량이 빈 봉은 평균에서 뺀다")
  void emptyVolumesSkipped() {
    Asset etf = asset("ETF");
    given(updateService.saveCandles("AAPL", FROM, TO)).willReturn(CandleSave.saved(3));
    given(assetRepository.findById("AAPL")).willReturn(Optional.of(etf));
    given(candleRepository.findBySymbolOrderByDateDesc("AAPL", PageRequest.of(0, 20))).willReturn(List.of(
      Candle.builder().symbol("AAPL").volume(15_000L).build(),
      Candle.builder().symbol("AAPL").build(),
      Candle.builder().symbol("AAPL").build()));

    service.collect(event(false));

    assertThat(etf.getActive()).isTrue();
    verify(assetRepository, never()).save(any());
  }

  @Test
  @DisplayName("캔들 · 배당을 저장해도 캔들 캐시 전체를 비우지 않는다(바뀐 날짜는 저장한 쪽이 비움)")
  void keepsCandleCachesWhenSaved() {
    given(updateService.saveCandles("AAPL", FROM, TO)).willReturn(CandleSave.saved(2));
    given(updateService.saveDividends("AAPL", FROM, TO)).willReturn(3);
    given(assetRepository.findById("AAPL")).willReturn(Optional.of(asset("EQUITY")));

    service.collect(event(true));

    verify(candleService, never()).evictCandleCaches();
    verify(candleService, never()).evictDividendYieldOrder();
  }

}
