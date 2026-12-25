package com.muscat.marketdata.domain.service.support;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;

import com.muscat.marketdata.domain.entity.Asset;
import com.muscat.marketdata.domain.port.AssetEventPort;
import com.muscat.marketdata.domain.repository.AdminJobRunRepository;
import java.time.LocalDate;
import java.util.List;
import java.util.stream.IntStream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
@DisplayName("전체 다시 받기 발행")
class CandleRefreshAllPublisherTest {

  private static final LocalDate FROM = LocalDate.of(1970, 1, 1);
  private static final LocalDate TO = LocalDate.of(2026, 9, 11);

  @Mock private AssetEventPort assetEventPort;
  @Mock private AdminJobRunRepository adminJobRunRepository;

  @InjectMocks private CandleRefreshAllPublisher publisher;

  @Test
  @DisplayName("받은 종목마다 기간을 넣어 배당까지 수집 이벤트를 발행한다")
  void 종목마다_발행() {
    Asset aapl = Asset.builder().symbol("AAPL").name("AAPL").build();
    Asset nvda = Asset.builder().symbol("NVDA").name("NVDA").build();

    publisher.publish("candle-refresh-all", List.of(aapl, nvda), FROM, TO);

    verify(assetEventPort).publishAssetCreated(aapl, true, FROM, TO, true);
    verify(assetEventPort).publishAssetCreated(nvda, true, FROM, TO, true);
    verifyNoMoreInteractions(assetEventPort);
    verifyNoInteractions(adminJobRunRepository);
  }

  @Test
  @DisplayName("발행이 세 번 연달아 실패하면 멈추고, 다시 누를 수 있게 실행 기록을 지운다")
  void stopsWhenPublishKeepsFailing() {
    List<Asset> assets = IntStream.range(0, 10).mapToObj(i -> Asset.builder().symbol("S" + i).build()).toList();
    willThrow(new IllegalStateException("broker down")).given(assetEventPort)
      .publishAssetCreated(any(), anyBoolean(), any(), any(), anyBoolean());

    publisher.publish("candle-refresh-all", assets, FROM, TO);

    verify(assetEventPort, times(3)).publishAssetCreated(any(), anyBoolean(), any(), any(), anyBoolean());
    verify(adminJobRunRepository).deleteById("candle-refresh-all");
  }

  @Test
  @DisplayName("한 종목 발행이 실패해도 나머지를 발행한다")
  void continuesAfterSingleFailure() {
    Asset fail = Asset.builder().symbol("FAIL").build();
    Asset aapl = Asset.builder().symbol("AAPL").build();
    willThrow(new IllegalStateException("broker down")).given(assetEventPort).publishAssetCreated(fail, true, FROM, TO, true);

    publisher.publish("candle-refresh-all", List.of(fail, aapl), FROM, TO);

    verify(assetEventPort).publishAssetCreated(aapl, true, FROM, TO, true);
    verifyNoInteractions(adminJobRunRepository);
  }
}
