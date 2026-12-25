package com.muscat.marketdata.datasource.common;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willReturn;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import com.muscat.marketdata.common.enums.CandleSaveOutcome;
import com.muscat.marketdata.common.enums.InactiveReason;
import com.muscat.marketdata.datasource.common.MarketDataProvider.CandleSource;
import com.muscat.marketdata.datasource.common.MarketDataProvider.DividendSource;
import com.muscat.marketdata.domain.entity.Asset;
import com.muscat.marketdata.domain.entity.Candle;
import com.muscat.marketdata.domain.model.CandleSave;
import com.muscat.marketdata.domain.port.AssetEventPort;
import com.muscat.marketdata.domain.repository.AssetRepository;
import com.muscat.marketdata.domain.repository.CandleRepository;
import com.muscat.marketdata.domain.repository.DividendRepository;
import com.muscat.marketdata.domain.service.CandleService;
import com.muscat.marketdata.domain.service.support.CollectionStats;
import com.muscat.marketdata.infra.kafka.DividendEventProducer;
import com.muscat.marketdata.infra.kafka.SplitEventProducer;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

// 공급원에 종목이 없을 때(야후 404) 오래 멈춘 활성 종목만 일봉 끊김으로 내리고 최근 일봉이 다시 오면 되살림
@ExtendWith(MockitoExtension.class)
@DisplayName("캔들 저장 - 공급원에 종목 없음")
class SourceCandleUpdateServiceNotFoundTest {

  private static final String SYMBOL = "COLA";
  private static final LocalDate TODAY = LocalDate.of(2026, 12, 18);
  private static final LocalDate FROM = LocalDate.of(2026, 12, 11);
  private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-18T00:00:00Z"), ZoneId.of("Asia/Seoul"));

  @Mock private CandleSource candleSource;
  @Mock private DividendSource dividendSource;
  @Mock private CandleRepository candleRepository;
  @Mock private DividendRepository dividendRepository;
  @Mock private AssetRepository assetRepository;
  @Mock private DividendEventProducer dividendEventProducer;
  @Mock private CollectionStats collectionStats;
  @Mock private AssetEventPort assetEventPort;
  @Mock private CandleService candleService;
  @Mock private SplitEventProducer splitEventProducer;

  @InjectMocks
  private SourceCandleUpdateService service;

  @BeforeEach
  void setUp() {
    ReflectionTestUtils.setField(service, "self", service);
    ReflectionTestUtils.setField(service, "clock", CLOCK);
    lenient().when(candleSource.fetchDailyAdjusted(SYMBOL, FROM, TODAY)).thenThrow(new SymbolNotFoundException(SYMBOL));
  }

  private Asset stored(LocalDate latestDate) {
    Asset asset = Asset.builder().symbol(SYMBOL).name("Columbus Acquisition Corp").build();
    if (latestDate != null) {
      asset.updateLatestClose(BigDecimal.TEN, latestDate);
    }
    given(assetRepository.findById(SYMBOL)).willReturn(Optional.of(asset));
    return asset;
  }

  @Test
  @DisplayName("마지막 일봉이 30일보다 오래됐으면 오늘 날짜 · 일봉 끊김 사유로 내리고 빈 응답으로 돌려준다")
  void 오래_멈춤_내림() {
    Asset asset = stored(LocalDate.of(2026, 11, 17));

    CandleSave saved = service.saveCandles(SYMBOL, FROM, TODAY);

    assertThat(saved).isEqualTo(CandleSave.notSaved(CandleSaveOutcome.EMPTY));
    assertThat(asset.getActive()).isFalse();
    assertThat(asset.getDelistedDate()).isEqualTo(TODAY);
    assertThat(asset.getInactiveReason()).isEqualTo(InactiveReason.NO_CANDLES);
    verify(assetRepository).save(asset);
    verify(candleService).evictDividendYieldOrder();
  }

  @Test
  @DisplayName("공급원이 일봉을 비워 줘도 마지막 일봉이 30일보다 오래됐으면 일봉 끊김 사유로 내린다")
  void 빈_일봉_오래_멈춤_내림() {
    willReturn(List.of()).given(candleSource).fetchDailyAdjusted(SYMBOL, FROM, TODAY);
    Asset asset = stored(LocalDate.of(2026, 11, 17));

    assertThat(service.saveCandles(SYMBOL, FROM, TODAY)).isEqualTo(CandleSave.notSaved(CandleSaveOutcome.EMPTY));

    assertThat(asset.getActive()).isFalse();
    assertThat(asset.getDelistedDate()).isEqualTo(TODAY);
    assertThat(asset.getInactiveReason()).isEqualTo(InactiveReason.NO_CANDLES);
    verify(assetRepository).save(asset);
  }

  @Test
  @DisplayName("마지막 일봉이 딱 30일 전이면 그대로 둔다")
  void 삼십일_경계_유지() {
    Asset asset = stored(LocalDate.of(2026, 11, 18));

    assertThat(service.saveCandles(SYMBOL, FROM, TODAY)).isEqualTo(CandleSave.notSaved(CandleSaveOutcome.EMPTY));

    assertThat(asset.getActive()).isTrue();
    verify(assetRepository, never()).save(any());
  }

  @Test
  @DisplayName("일봉을 한 번도 받지 못한 종목은 막 상장했을 수 있어 그대로 둔다")
  void 일봉_없음_유지() {
    Asset asset = stored(null);

    assertThat(service.saveCandles(SYMBOL, FROM, TODAY)).isEqualTo(CandleSave.notSaved(CandleSaveOutcome.EMPTY));

    assertThat(asset.getActive()).isTrue();
    verify(assetRepository, never()).save(any());
  }

  @Test
  @DisplayName("이미 내려간 종목은 다시 저장하지 않는다")
  void 이미_내려감() {
    Asset asset = stored(LocalDate.of(2026, 10, 1));
    asset.delist(LocalDate.of(2026, 11, 1));

    assertThat(service.saveCandles(SYMBOL, FROM, TODAY)).isEqualTo(CandleSave.notSaved(CandleSaveOutcome.EMPTY));

    assertThat(asset.getDelistedDate()).isEqualTo(LocalDate.of(2026, 11, 1));
    verify(assetRepository, never()).save(any());
  }

  private static Candle candle(LocalDate date) {
    return Candle.builder().symbol(SYMBOL).date(date).currency("USD")
      .open(BigDecimal.TEN).high(BigDecimal.TEN).low(BigDecimal.TEN).close(BigDecimal.TEN).adjustedClose(BigDecimal.TEN)
      .volume(1000L).dividendAmount(BigDecimal.ZERO).splitCoefficient(BigDecimal.ONE).build();
  }

  @Test
  @DisplayName("일봉 끊김으로 내린 종목은 30일 안의 일봉이 다시 들어오면 되살린다")
  void 일봉_다시_들어옴_되살림() {
    LocalDate fresh = LocalDate.of(2026, 11, 18);
    willReturn(List.of(candle(fresh))).given(candleSource).fetchDailyAdjusted(SYMBOL, FROM, TODAY);
    Asset asset = stored(LocalDate.of(2026, 10, 1));
    asset.delistForNoCandles(LocalDate.of(2026, 11, 1));

    assertThat(service.saveCandles(SYMBOL, FROM, TODAY)).isEqualTo(CandleSave.saved(1));

    assertThat(asset.getActive()).isTrue();
    assertThat(asset.getDelistedDate()).isNull();
    assertThat(asset.getInactiveReason()).isNull();
    assertThat(asset.getLatestDate()).isEqualTo(fresh);
    verify(assetRepository).save(asset);
    verify(candleService).evictDividendYieldOrder();
  }

  @Test
  @DisplayName("일봉 끊김으로 내린 종목에 30일보다 오래된 일봉만 들어오면 그대로 둔다")
  void 오래된_일봉만_들어옴_유지() {
    willReturn(List.of(candle(LocalDate.of(2026, 11, 17)))).given(candleSource).fetchDailyAdjusted(SYMBOL, FROM, TODAY);
    Asset asset = stored(LocalDate.of(2026, 10, 1));
    asset.delistForNoCandles(LocalDate.of(2026, 11, 1));

    assertThat(service.saveCandles(SYMBOL, FROM, TODAY)).isEqualTo(CandleSave.saved(1));

    assertThat(asset.getActive()).isFalse();
    assertThat(asset.getInactiveReason()).isEqualTo(InactiveReason.NO_CANDLES);
    verify(candleService, never()).evictDividendYieldOrder();
  }

  @Test
  @DisplayName("관리자가 지운 종목은 최근 일봉이 들어오면 최신 종가 날짜만 바꾸고 되살리지 않는다")
  void 관리자_삭제_유지() {
    willReturn(List.of(candle(TODAY))).given(candleSource).fetchDailyAdjusted(SYMBOL, FROM, TODAY);
    Asset asset = stored(LocalDate.of(2026, 10, 1));
    asset.deleteByAdmin(LocalDate.of(2026, 11, 1));

    assertThat(service.saveCandles(SYMBOL, FROM, TODAY)).isEqualTo(CandleSave.saved(1));

    assertThat(asset.getActive()).isFalse();
    assertThat(asset.getInactiveReason()).isEqualTo(InactiveReason.ADMIN_DELETED);
    assertThat(asset.getLatestDate()).isEqualTo(TODAY);
  }
}
