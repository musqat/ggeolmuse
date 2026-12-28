package com.muscat.marketdata.datasource.common;

import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import com.muscat.marketdata.domain.service.support.TaskRuns;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.util.ReflectionTestUtils;

@DisplayName("놓친 아침 일봉 갱신")
class CandleCatchUpTest {

  private static final ZoneId KST = ZoneId.of("Asia/Seoul");
  // 2026-12-28 월요일 0시(서울)
  private static final Instant MONDAY = Instant.parse("2026-12-27T15:00:00Z");
  private static final String CRON = "0 30 7 * * MON-FRI";

  private final MarketDataScheduler scheduler = mock(MarketDataScheduler.class);
  private final TaskRuns taskRuns = mock(TaskRuns.class);

  private void startAt(String seoul, String cron, boolean enabled) {
    CandleCatchUp catchUp = new CandleCatchUp(scheduler, taskRuns,
      Clock.fixed(LocalDateTime.parse(seoul).atZone(KST).toInstant(), KST));
    ReflectionTestUtils.setField(catchUp, "enabled", enabled);
    ReflectionTestUtils.setField(catchUp, "cron", cron);
    ReflectionTestUtils.setField(catchUp, "zone", KST);
    catchUp.runIfMissed();
  }

  @ParameterizedTest
  @DisplayName("평일 07:30 을 지나 뜨고 오늘 기록이 없으면 한 번 돌린다(07:30 전과 주말은 안 돌림)")
  @CsvSource({"2026-12-28T07:29:59,0", "2026-12-28T07:40:00,1", "2026-12-27T07:40:00,0", "2026-12-26T12:00:00,0"})
  void runsWhenMissed(String startedAt, int runs) {
    startAt(startedAt, CRON, true);

    verify(scheduler, times(runs)).updateCandles();
  }

  @ParameterizedTest
  @DisplayName("오늘 이미 발행했거나 수집을 마쳤으면 다시 떠도 돌리지 않는다")
  @ValueSource(strings = {TaskRuns.CANDLE_PUBLISH, TaskRuns.CANDLES})
  void skipsWhenAlreadyRun(String task) {
    given(taskRuns.succeededSince(task, MONDAY)).willReturn(true);

    startAt("2026-12-28T15:00:00", CRON, true);

    verify(scheduler, never()).updateCandles();
  }

  @Test
  @DisplayName("종목 수집이나 갱신 cron 을 끄면 돌리지 않는다")
  void skipsWhenDisabled() {
    startAt("2026-12-28T07:40:00", CRON, false);
    startAt("2026-12-28T07:40:00", "-", true);

    verify(scheduler, never()).updateCandles();
  }
}
