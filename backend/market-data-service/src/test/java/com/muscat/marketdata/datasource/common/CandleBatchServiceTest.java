package com.muscat.marketdata.datasource.common;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import com.muscat.marketdata.config.MarketDataProperties;
import com.muscat.marketdata.domain.dto.BatchResult;
import com.muscat.marketdata.domain.entity.Asset;
import com.muscat.marketdata.domain.model.CandleSave;
import com.muscat.marketdata.domain.repository.AssetRepository;
import com.muscat.marketdata.domain.service.CandleService;
import com.muscat.marketdata.domain.service.CandleUpdateService;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

// 종목마다 최대 3번 재시도, 실패한 종목은 세고 넘어감(대기 시간 0)
@DisplayName("캔들 일괄 수집")
class CandleBatchServiceTest {

  private static final LocalDate FROM = LocalDate.of(2024, 1, 1);
  private static final LocalDate TO = LocalDate.of(2024, 3, 31);

  private final AssetRepository assetRepository = mock(AssetRepository.class);
  private final CandleUpdateService updateService = mock(CandleUpdateService.class);
  private final MarketDataProperties properties = new MarketDataProperties();
  private final CandleService candleService = mock(CandleService.class);
  private final CandleBatchService service = new CandleBatchService(assetRepository, updateService, properties, candleService);

  @BeforeEach
  void setUp() {
    properties.getBatch().setMillisPerMinute(0);
    ReflectionTestUtils.setField(service, "requestsPerMinute", 5);
    ReflectionTestUtils.setField(service, "maxRetryAttempts", 3);
    ReflectionTestUtils.setField(service, "initialBackoffMs", 0L);
    given(assetRepository.findAll()).willReturn(List.of(asset("MSFT"), asset("AAPL"), asset("AAPL")));
  }

  private static Asset asset(String symbol) {
    return Asset.builder().symbol(symbol).build();
  }

  @Test
  @DisplayName("종목 코드는 중복을 빼고 정렬한다")
  void loadSymbols() {
    assertThat(service.loadSymbols()).containsExactly("AAPL", "MSFT");
  }

  @Test
  @DisplayName("배당을 넣으면 캔들과 배당을 같이, 빼면 캔들만 받고 저장 건수를 더한다")
  void collectsAll() {
    given(updateService.saveBoth(anyString(), any(), any())).willReturn(10);
    given(updateService.saveCandles(anyString(), any(), any())).willReturn(CandleSave.saved(7));

    BatchResult both = service.collectAll(FROM, TO, true);
    BatchResult candlesOnly = service.collectAll(FROM, TO, false);

    assertThat(both).isEqualTo(new BatchResult(2, 2, 0, 20, FROM, TO));
    assertThat(candlesOnly).isEqualTo(new BatchResult(2, 2, 0, 14, FROM, TO));
  }

  @Test
  @DisplayName("두 번 실패해도 세 번째에 받으면 성공이고, 세 번 다 실패하면 실패로 세고 다음 종목으로 간다")
  void retriesThenCountsFailure() {
    given(updateService.saveCandles("AAPL", FROM, TO))
      .willThrow(new IllegalStateException("429")).willThrow(new IllegalStateException("429")).willReturn(CandleSave.saved(5));
    given(updateService.saveCandles("MSFT", FROM, TO)).willThrow(new IllegalStateException("down"));

    BatchResult result = service.collectAll(FROM, TO, false);

    assertThat(result).isEqualTo(new BatchResult(2, 1, 1, 5, FROM, TO));
    verify(updateService, times(3)).saveCandles("AAPL", FROM, TO);
    verify(updateService, times(3)).saveCandles("MSFT", FROM, TO);
    verify(updateService, never()).saveBoth(anyString(), any(), any());
  }

  @Test
  @DisplayName("재시도 횟수를 0 으로 두어도 종목마다 한 번은 받는다")
  void zeroRetriesStillTriesOnce() {
    ReflectionTestUtils.setField(service, "maxRetryAttempts", 0);
    given(updateService.saveCandles(anyString(), any(), any())).willReturn(CandleSave.saved(7));

    BatchResult result = service.collectAll(FROM, TO, false);

    assertThat(result).isEqualTo(new BatchResult(2, 2, 0, 14, FROM, TO));
    verify(updateService, times(1)).saveCandles("AAPL", FROM, TO);
  }

  @Test
  @DisplayName("저장한 기록이 있으면 끝에 캔들 캐시를 한 번 비우고, 없으면 그대로 둔다")
  void evictsCandleCachesOnceWhenSaved() {
    given(updateService.saveCandles(anyString(), any(), any()))
      .willReturn(CandleSave.saved(7), CandleSave.saved(7), CandleSave.saved(0));

    service.collectAll(FROM, TO, false);
    service.collectAll(FROM, TO, false);

    verify(candleService, times(1)).evictCandleCaches();
  }
}
