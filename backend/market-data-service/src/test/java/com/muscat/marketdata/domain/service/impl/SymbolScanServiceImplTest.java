package com.muscat.marketdata.domain.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import com.muscat.marketdata.domain.repository.CandleRepository;
import com.muscat.marketdata.domain.service.SymbolScanService;
import com.muscat.marketdata.domain.service.SymbolScanService.Kind;
import com.muscat.marketdata.domain.service.support.AdminJobState;
import com.muscat.marketdata.domain.service.support.AdminJobStates;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabase;

@ExtendWith(MockitoExtension.class)
@DisplayName("종목 탐색(분할 · 일봉 빈 구간)")
class SymbolScanServiceImplTest {

  private static final LocalDate FROM = LocalDate.of(2026, 8, 1);
  private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-24T03:00:00Z"), ZoneId.of("Asia/Seoul"));

  @Mock
  private CandleRepository candleRepository;

  private EmbeddedDatabase db;
  private SymbolScanService service;

  @BeforeEach
  void setUp() {
    db = AdminJobStates.database();
    service = pod();
    lenient().when(candleRepository.findSymbolsWithSplits(FROM)).thenReturn(List.of("AAPL", "NVDA"));
    lenient().when(candleRepository.findSymbolsWithGaps(FROM, SymbolScanServiceImpl.MIN_GAP_DAYS)).thenReturn(List.of("BXP"));
  }

  @AfterEach
  void tearDown() {
    db.shutdown();
  }

  private SymbolScanService pod() {
    AdminJobState state = AdminJobStates.pod(db);
    return new SymbolScanServiceImpl(candleRepository, AdminJobStates.jobs(state), state, CLOCK);
  }

  @Test
  @DisplayName("종류마다 찾은 종목을 따로 남기고 다른 파드에서도 보인다")
  void resultPerKind() {
    assertThat(service.start(Kind.SPLITS, FROM)).isTrue();
    assertThat(service.start(Kind.GAPS, FROM)).isTrue();

    SymbolScanService otherPod = pod();
    assertThat(otherPod.getLast(Kind.SPLITS).getSymbols()).containsExactly("AAPL", "NVDA");
    assertThat(otherPod.getLast(Kind.SPLITS).getCount()).isEqualTo(2);
    assertThat(otherPod.getLast(Kind.GAPS).getSymbols()).containsExactly("BXP");
    assertThat(otherPod.getLast(Kind.GAPS).getFrom()).isEqualTo(FROM);
    assertThat(otherPod.getLast(Kind.GAPS).getFinishedAt()).isEqualTo(CLOCK.instant());
    assertThat(otherPod.isRunning(Kind.SPLITS)).isFalse();
  }

  @Test
  @DisplayName("빈 구간 탐색은 시작일이 없으면 최근 2년을 찾는다")
  void defaultGapPeriod() {
    service.start(Kind.GAPS, null);

    verify(candleRepository).findSymbolsWithGaps(LocalDate.of(2024, 12, 24), SymbolScanServiceImpl.MIN_GAP_DAYS);
  }

  @ParameterizedTest
  @EnumSource(Kind.class)
  @DisplayName("다른 파드가 돌리는 탐색은 진행 중으로 보이고 이 파드에서 시작하지 않는다")
  void otherPodRunning(Kind kind) {
    AdminJobStates.pod(db).tryStart(SymbolScanServiceImpl.jobName(kind));

    assertThat(service.isRunning(kind)).isTrue();
    assertThat(service.start(kind, FROM)).isFalse();
    verifyNoInteractions(candleRepository);
  }

  @Test
  @DisplayName("조회가 실패하면 빈 결과에 오류를 담고 진행 표시를 내린다")
  void failureRecorded() {
    given(candleRepository.findSymbolsWithSplits(FROM)).willThrow(new IllegalStateException("db down"));

    service.start(Kind.SPLITS, FROM);

    assertThat(service.getLast(Kind.SPLITS).getCount()).isZero();
    assertThat(service.getLast(Kind.SPLITS).getSymbols()).isEmpty();
    assertThat(service.getLast(Kind.SPLITS).getError()).isEqualTo("db down");
    assertThat(service.isRunning(Kind.SPLITS)).isFalse();
  }

  @ParameterizedTest
  @CsvSource({"SPLITS,unadjusted-scan", "GAPS,candle-gap-scan"})
  @DisplayName("테이블에 저장된 탐색 결과를 읽는다")
  void storedDetail(Kind kind, String name) {
    new JdbcTemplate(db).update("INSERT INTO admin_job_state (name, running, heartbeat_at, detail) VALUES (?, FALSE, now(), ?)",
      name, """
        {"from":"2020-01-01","count":1,"symbols":["NVDA"],"finishedAt":"2026-12-22T00:00:00Z","tookMillis":800,"error":null}""");

    SymbolScanService.Result last = service.getLast(kind);

    assertThat(last.getSymbols()).containsExactly("NVDA");
    assertThat(last.getFinishedAt()).isEqualTo(Instant.parse("2026-12-22T00:00:00Z"));
    assertThat(last.getTookMillis()).isEqualTo(800);
  }
}
