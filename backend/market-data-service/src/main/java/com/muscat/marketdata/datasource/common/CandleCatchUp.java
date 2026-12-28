package com.muscat.marketdata.datasource.common;

import com.muscat.marketdata.datasource.fixed.FixedQuoteSource;
import com.muscat.marketdata.domain.service.support.TaskRuns;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.annotation.Profile;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Async;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.scheduling.support.CronExpression;
import org.springframework.stereotype.Component;

// 정한 시각을 지나 뜬 날 아침 일봉 갱신을 한 번 돌림(cron 은 지난 시각을 뒤늦게 실행하지 않음)
@Slf4j
@Component
@Profile("!" + FixedQuoteSource.PROFILE)
@RequiredArgsConstructor
public class CandleCatchUp {

  private final MarketDataScheduler scheduler;
  private final TaskRuns taskRuns;
  private final Clock clock;

  @Value("${marketdata.symbol-collection.enabled:false}")
  private boolean enabled;

  @Value("${yahoo.scheduler.candle.cron:0 30 7 * * MON-FRI}")
  private String cron;

  @Value("${yahoo.scheduler.zone:Asia/Seoul}")
  private ZoneId zone;

  // 두 파드가 함께 떠도 updateCandles 의 락으로 한 번
  @Async
  @EventListener(ApplicationReadyEvent.class)
  public void runIfMissed() {
    if (enabled && missedToday()) {
      log.info("[스케줄러] 오늘 캔들 업데이트 시각을 지나 떠서 지금 돌림");
      scheduler.updateCandles();
    }
  }

  // 오늘 돌 시각이 지났고 오늘 발행 · 수집 기록이 없음
  private boolean missedToday() {
    if (Scheduled.CRON_DISABLED.equals(cron)) {
      return false;
    }
    ZonedDateTime now = ZonedDateTime.now(clock.withZone(zone));
    ZonedDateTime midnight = now.toLocalDate().atStartOfDay(zone);
    ZonedDateTime due = CronExpression.parse(cron).next(midnight.minusSeconds(1));
    if (due == null || due.isAfter(now)) {
      return false;
    }
    Instant today = midnight.toInstant();
    return !taskRuns.succeededSince(TaskRuns.CANDLE_PUBLISH, today) && !taskRuns.succeededSince(TaskRuns.CANDLES, today);
  }
}
