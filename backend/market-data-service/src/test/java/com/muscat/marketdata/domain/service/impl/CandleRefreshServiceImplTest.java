package com.muscat.marketdata.domain.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import com.muscat.marketdata.common.enums.response.MarketDataResponse;
import com.muscat.marketdata.common.exception.MarketDataException;
import com.muscat.marketdata.domain.entity.AdminJobRun;
import com.muscat.marketdata.domain.entity.Asset;
import com.muscat.marketdata.domain.model.CandleRefreshResult;
import com.muscat.marketdata.domain.port.AssetEventPort;
import com.muscat.marketdata.domain.repository.AdminJobRunRepository;
import com.muscat.marketdata.domain.repository.AssetRepository;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
@DisplayName("관리자 캔들 재수집")
class CandleRefreshServiceImplTest {

  private static final String JOB = "candle-refresh-all";

  @Mock private AssetRepository assetRepository;
  @Mock private AssetEventPort assetEventPort;
  @Mock private AdminJobRunRepository adminJobRunRepository;

  @Spy private Clock clock = Clock.systemDefaultZone();

  @InjectMocks private CandleRefreshServiceImpl service;

  private static Asset asset(String symbol, boolean active) {
    return Asset.builder().symbol(symbol).name(symbol).active(active).build();
  }

  @Test
  @DisplayName("심볼을 다듬어 대문자로 찾고, 활성 종목만 배당까지 발행하며, 비활성은 세지 않고 없는 종목은 따로 돌려준다")
  void refresh_PublishesActiveOnly() {
    Asset aapl = asset("AAPL", true);
    given(assetRepository.findById("AAPL")).willReturn(Optional.of(aapl));
    given(assetRepository.findById("DEAD")).willReturn(Optional.of(asset("DEAD", false)));
    given(assetRepository.findById("GONE")).willReturn(Optional.empty());

    CandleRefreshResult result = service.refresh(List.of(" aapl ", "DEAD", "gone"), LocalDate.of(2020, 1, 1));

    assertThat(result.requested()).isEqualTo(3);
    assertThat(result.published()).isEqualTo(1);
    assertThat(result.notFound()).containsExactly("GONE");
    assertThat(result.from()).isEqualTo(LocalDate.of(2020, 1, 1));
    assertThat(result.to()).isEqualTo(LocalDate.now(ZoneId.of("America/New_York")));
    verify(assetEventPort).publishAssetCreated(aapl, true, LocalDate.of(2020, 1, 1), result.to(), true);
    verify(assetEventPort, never()).publishAssetCreated(argThat(a -> a.getSymbol().equals("DEAD")), anyBoolean(), any(), any(), anyBoolean());
  }

  @Test
  @DisplayName("시작일이 없으면 1970-01-01 부터, 종목이 없으면 아무것도 발행하지 않는다")
  void refresh_Defaults() {
    CandleRefreshResult result = service.refresh(null, null);

    assertThat(result.requested()).isZero();
    assertThat(result.from()).isEqualTo(LocalDate.of(1970, 1, 1));
    verifyNoInteractions(assetEventPort);
  }

  @Test
  @DisplayName("전체 재수집은 첫 종목부터 나눠 발행할 기록만 남기고 바로 발행하지 않는다")
  void refreshAll_RecordsOnly() {
    given(assetRepository.countByActiveTrue()).willReturn(10_191L);
    given(adminJobRunRepository.save(any(AdminJobRun.class))).willAnswer(invocation -> invocation.getArgument(0));

    AdminJobRun run = service.refreshAll();

    assertThat(run.getName()).isEqualTo(JOB);
    assertThat(run.getPublished()).isEqualTo(10_191);
    assertThat(run.getLastRunAt()).isNotNull();
    assertThat(run.isPublishing()).isTrue();
    assertThat(run.getCursorSymbol()).isEmpty();
    verifyNoInteractions(assetEventPort);
  }

  @Test
  @DisplayName("앞의 전체 재수집을 아직 발행 중이면 며칠이 지나도 거절한다")
  void refreshAll_RejectsWhilePublishing() {
    AdminJobRun run = AdminJobRun.fromFirstSymbol(JOB, LocalDateTime.now(ZoneId.of("Asia/Seoul")).minusDays(3), 10);
    given(adminJobRunRepository.findById(JOB)).willReturn(Optional.of(run));

    assertThatThrownBy(() -> service.refreshAll())
      .isInstanceOf(MarketDataException.class)
      .hasMessage(MarketDataResponse.CANDLE_REFRESH_TOO_SOON.getMessage());
    verify(adminJobRunRepository, never()).save(any());
  }

  @Test
  @DisplayName("전체 재수집을 한 지 6시간이 안 됐으면 거절하고, 지났으면 다시 발행한다")
  void refreshAll_RejectsWithinCooldown() {
    LocalDateTime now = LocalDateTime.now(ZoneId.of("Asia/Seoul"));
    given(adminJobRunRepository.findById(JOB)).willReturn(Optional.of(new AdminJobRun(JOB, now.minusHours(5), 2)));

    assertThatThrownBy(() -> service.refreshAll())
      .isInstanceOf(MarketDataException.class)
      .hasMessage(MarketDataResponse.CANDLE_REFRESH_TOO_SOON.getMessage());
    verify(adminJobRunRepository, never()).save(any());

    given(adminJobRunRepository.findById(JOB)).willReturn(Optional.of(new AdminJobRun(JOB, now.minusHours(7), 2)));
    service.refreshAll();

    verify(adminJobRunRepository).save(any());
  }

  @Test
  @DisplayName("마지막 전체 재수집 기록은 있으면 그대로, 없으면 비어 있다")
  void lastRefreshAll() {
    AdminJobRun run = new AdminJobRun(JOB, LocalDateTime.of(2026, 9, 12, 14, 3), 7812);
    given(adminJobRunRepository.findById(JOB)).willReturn(Optional.of(run)).willReturn(Optional.empty());

    assertThat(service.lastRefreshAll()).contains(run);
    assertThat(service.lastRefreshAll()).isEmpty();
  }
}
