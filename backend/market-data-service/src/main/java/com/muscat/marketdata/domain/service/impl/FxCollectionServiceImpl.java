package com.muscat.marketdata.domain.service.impl;

import com.muscat.marketdata.common.enums.FxCollectMode;
import com.muscat.marketdata.config.MarketDataProperties;
import com.muscat.marketdata.datasource.common.FxDataCollector;
import com.muscat.marketdata.domain.entity.AdminJobRun;
import com.muscat.marketdata.domain.entity.FxRate;
import com.muscat.marketdata.domain.model.FxCollectProgress;
import com.muscat.marketdata.domain.model.FxCollectStatus;
import com.muscat.marketdata.domain.repository.AdminJobRunRepository;
import com.muscat.marketdata.domain.repository.FxRateRepository;
import com.muscat.marketdata.domain.service.FxCollectionService;
import com.muscat.marketdata.domain.service.support.AdminJobState;
import com.muscat.marketdata.domain.service.support.AdminJobs;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

// 관리자 환율 수집(빠진 날 채우기 · 전체 받기, 최근 날부터, 백그라운드로 하나만 실행 · 진행과 마지막 결과는 파드 사이 공유)
@Slf4j
@Service
@RequiredArgsConstructor
public class FxCollectionServiceImpl implements FxCollectionService {

  static final String JOB_NAME = "fx-collect";
  // 원천이 이만큼 연속으로 값을 안 주면 멈춤(설 · 추석 연휴보다 길게)
  static final int MAX_CONSECUTIVE_FAILURES = 10;
  private static final int RECENT_MISSING = 10;
  private static final ZoneId KST = ZoneId.of("Asia/Seoul");

  private final FxDataCollector collector;
  private final FxRateRepository fxRateRepository;
  private final AdminJobRunRepository adminJobRunRepository;
  private final MarketDataProperties properties;
  private final AdminJobs jobs;
  private final AdminJobState jobState;
  private final Clock clock;

  @Override
  public boolean start(FxCollectMode mode) {
    return jobs.start(JOB_NAME, () -> collect(mode));
  }

  // 최근 날부터 받아 저장하고 마지막 진행을 돌려줌
  private FxCollectProgress collect(FxCollectMode mode) {
    FxCollectProgress current = FxCollectProgress.builder().mode(mode).startedAt(LocalDateTime.now(clock.withZone(KST))).build();
    jobState.save(JOB_NAME, current);
    try {
      LocalDate today = LocalDate.now(clock.withZone(KST));
      LocalDate start = properties.getFxIngest().getStartDate();
      List<LocalDate> dates = mode == FxCollectMode.MISSING
        ? collector.missingWeekdays(start, today)
        : FxDataCollector.weekdays(start, today);
      current = current.toBuilder().total(dates.size()).build();
      jobState.save(JOB_NAME, current);
      log.info("[환율수집] 관리자 {} 시작: {}일", mode, dates.size());

      int consecutiveFailures = 0;
      for (LocalDate date : dates.reversed()) {
        boolean filled = fetchAndSave(date);
        consecutiveFailures = filled ? 0 : consecutiveFailures + 1;
        current = current.toBuilder()
          .processed(current.getProcessed() + 1)
          .filled(current.getFilled() + (filled ? 1 : 0))
          .failed(current.getFailed() + (filled ? 0 : 1))
          .lastDate(date)
          .build();
        if (consecutiveFailures >= MAX_CONSECUTIVE_FAILURES) {
          current = current.toBuilder().stoppedReason(String.format(
            "원천이 연속 %d 영업일 환율을 주지 않아 멈춤(마지막 처리일 %s)", MAX_CONSECUTIVE_FAILURES, date)).build();
          log.warn("[환율수집] 관리자 {} 멈춤: {}", mode, current.getStoppedReason());
          break;
        }
        jobState.save(JOB_NAME, current);
      }

      current = current.toBuilder().finishedAt(LocalDateTime.now(clock.withZone(KST))).build();
      adminJobRunRepository.save(new AdminJobRun(JOB_NAME, current.getFinishedAt(), current.getFilled()));
      log.info("[환율수집] 관리자 {} 끝: 처리 {} · 채움 {} · 실패 {}",
        mode, current.getProcessed(), current.getFilled(), current.getFailed());
    } catch (Exception e) {
      log.error("[환율수집] 관리자 {} 실패", mode, e);
      current = current.toBuilder().finishedAt(LocalDateTime.now(clock.withZone(KST))).stoppedReason(e.getMessage()).build();
    }
    return current;
  }

  // 그 날짜 환율을 받아 저장(받으면 true)
  private boolean fetchAndSave(LocalDate date) {
    try {
      Optional<FxRate> rate = collector.collectSingleDate(date, true);
      rate.ifPresent(fxRateRepository::save);
      return rate.isPresent();
    } catch (Exception e) {
      log.debug("[환율수집] 못 받음: date={}, error={}", date, e.getMessage());
      return false;
    }
  }

  @Override
  public boolean isRunning() {
    return jobState.isRunning(JOB_NAME);
  }

  @Override
  public FxCollectProgress lastProgress() {
    return jobState.detail(JOB_NAME, FxCollectProgress.class).orElse(null);
  }

  @Override
  public FxCollectStatus status() {
    List<LocalDate> missing = collector.missingWeekdays(properties.getFxIngest().getStartDate(), LocalDate.now(clock.withZone(KST)));
    FxCollectProgress last = lastProgress();
    if (last == null) {
      last = adminJobRunRepository.findById(JOB_NAME)
        .map(run -> FxCollectProgress.builder().finishedAt(run.getLastRunAt()).filled(run.getPublished()).build())
        .orElse(null);
    }
    return new FxCollectStatus(missing.size(), missing.reversed().stream().limit(RECENT_MISSING).toList(), isRunning(), last);
  }
}
