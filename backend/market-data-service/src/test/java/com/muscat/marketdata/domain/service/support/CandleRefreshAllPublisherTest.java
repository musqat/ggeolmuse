package com.muscat.marketdata.domain.service.support;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;

import com.muscat.marketdata.domain.entity.AdminJobRun;
import com.muscat.marketdata.domain.entity.Asset;
import com.muscat.marketdata.domain.port.AssetEventPort;
import com.muscat.marketdata.domain.repository.AdminJobRunRepository;
import com.muscat.marketdata.domain.repository.AssetRepository;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Limit;

@ExtendWith(MockitoExtension.class)
@DisplayName("전체 다시 받기 발행")
class CandleRefreshAllPublisherTest {

  private static final String JOB = "candle-refresh-all";
  private static final ZoneId KST = ZoneId.of("Asia/Seoul");
  private static final LocalDate FROM = LocalDate.of(1970, 1, 1);
  private static final LocalDateTime AFTERNOON = LocalDateTime.of(2026, 9, 11, 15, 0);
  // 서울 09-11 15시는 뉴욕 09-11 새벽
  private static final LocalDate TO = LocalDate.of(2026, 9, 11);
  private static final Limit TWENTY = Limit.of(20);

  @Mock private AssetEventPort assetEventPort;
  @Mock private AssetRepository assetRepository;
  @Mock private AdminJobRunRepository adminJobRunRepository;

  private final AdminJobRun run = AdminJobRun.fromFirstSymbol(JOB, AFTERNOON, 3);

  @BeforeEach
  void running() {
    lenient().when(adminJobRunRepository.findById(JOB)).thenReturn(Optional.of(run));
  }

  private CandleRefreshAllPublisher publisherAt(LocalDateTime seoul) {
    return new CandleRefreshAllPublisher(assetEventPort, assetRepository, adminJobRunRepository,
      Clock.fixed(seoul.atZone(KST).toInstant(), KST));
  }

  private static Asset asset(String symbol) {
    return Asset.builder().symbol(symbol).name(symbol).build();
  }

  private void next(String after, Asset... assets) {
    given(assetRepository.findByActiveTrueAndSymbolGreaterThanOrderBySymbolAsc(after, TWENTY)).willReturn(List.of(assets));
  }

  @Test
  @DisplayName("한 번에 20종목까지만 배당까지 발행하고, 마지막 종목을 남겨 다음 차례에 그 뒤부터 이어간다")
  void resumesAfterLastSymbol() {
    Asset aapl = asset("AAPL");
    Asset ko = asset("KO");
    Asset nvda = asset("NVDA");
    next("", aapl, ko);
    next("KO", nvda);

    publisherAt(AFTERNOON).publishNext();
    assertThat(run.getCursorSymbol()).isEqualTo("KO");
    publisherAt(AFTERNOON).publishNext();
    assertThat(run.getCursorSymbol()).isEqualTo("NVDA");

    verify(assetEventPort).publishAssetCreated(aapl, true, FROM, TO, true);
    verify(assetEventPort).publishAssetCreated(ko, true, FROM, TO, true);
    verify(assetEventPort).publishAssetCreated(nvda, true, FROM, TO, true);
    verifyNoMoreInteractions(assetEventPort);
  }

  @Test
  @DisplayName("남은 종목이 없으면 끝난 것으로 남기고 더 발행하지 않는다")
  void finishes() {
    next("");

    publisherAt(AFTERNOON).publishNext();
    publisherAt(AFTERNOON).publishNext();

    assertThat(run.isPublishing()).isFalse();
    verify(adminJobRunRepository).save(run);
    verifyNoInteractions(assetEventPort);
  }

  @Test
  @DisplayName("발행이 실패하면 멈추고 다음 차례에 그 종목부터 다시 발행한다")
  void retriesFailedSymbol() {
    Asset aapl = asset("AAPL");
    Asset ko = asset("KO");
    Asset nvda = asset("NVDA");
    next("", aapl, ko, nvda);
    willThrow(new IllegalStateException("broker down")).given(assetEventPort).publishAssetCreated(ko, true, FROM, TO, true);
    lenient().doNothing().when(assetEventPort).publishAssetCreated(aapl, true, FROM, TO, true);

    publisherAt(AFTERNOON).publishNext();

    assertThat(run.getCursorSymbol()).isEqualTo("AAPL");
    verify(assetEventPort, never()).publishAssetCreated(nvda, true, FROM, TO, true);
    verify(adminJobRunRepository).save(run);
  }

  @ParameterizedTest
  @DisplayName("아침 일봉 갱신 시간(07 ~ 09시)에는 발행하지 않는다")
  @CsvSource({"06:59,true", "07:00,false", "08:59,false", "09:00,true"})
  void pausesDuringMorningUpdate(String time, boolean publishes) {
    lenient().when(assetRepository.findByActiveTrueAndSymbolGreaterThanOrderBySymbolAsc("", TWENTY))
      .thenReturn(List.of(asset("AAPL")));

    publisherAt(LocalDateTime.parse("2026-09-11T" + time)).publishNext();

    assertThat(run.getCursorSymbol()).isEqualTo(publishes ? "AAPL" : "");
  }

  @Test
  @DisplayName("전체 다시 받기를 하지 않았으면 아무것도 하지 않는다")
  void nothingToPublish() {
    given(adminJobRunRepository.findById(JOB)).willReturn(Optional.empty());

    publisherAt(AFTERNOON).publishNext();

    verifyNoInteractions(assetEventPort, assetRepository);
    verify(adminJobRunRepository, never()).save(any());
  }
}
