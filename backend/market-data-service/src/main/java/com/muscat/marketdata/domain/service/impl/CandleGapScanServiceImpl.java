package com.muscat.marketdata.domain.service.impl;

import com.muscat.marketdata.domain.repository.CandleRepository;
import com.muscat.marketdata.domain.service.CandleGapScanService;
import com.muscat.marketdata.domain.service.support.AdminJobState;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

// 일봉이 오래 빈 종목 탐색(전 종목 일봉을 훑어 게이트웨이 30초 제한 밖 백그라운드 실행, 진행 중 · 마지막 결과는 파드 사이 공유)
@Slf4j
@Service
@RequiredArgsConstructor
public class CandleGapScanServiceImpl implements CandleGapScanService {

  static final String JOB_NAME = "candle-gap-scan";
  // 두 일봉 사이가 이 일수를 넘으면 빈 구간(가장 긴 연휴도 4 ~ 5일)
  static final int MIN_GAP_DAYS = 20;
  private static final int DEFAULT_YEARS = 2;

  private final CandleRepository candleRepository;
  private final AdminJobState jobState;
  private final Clock clock;

  // self-injection(같은 빈에서 직접 부르면 @Async 프록시를 안 탐)
  @Lazy
  @Autowired
  private CandleGapScanService self;

  @Override
  public boolean isRunning() {
    return jobState.isRunning(JOB_NAME);
  }

  @Override
  public Result getLast() {
    return jobState.detail(JOB_NAME, Result.class).orElse(null);
  }

  /** 이미 돌고 있으면 false */
  @Override
  public boolean start(LocalDate from) {
    if (!jobState.tryStart(JOB_NAME)) {
      return false;
    }
    self.scan(from == null ? LocalDate.now(clock).minusYears(DEFAULT_YEARS) : from);
    return true;
  }

  @Async
  @Override
  public void scan(LocalDate from) {
    long begin = System.currentTimeMillis();
    log.info("[빈구간탐색] 시작: from={}", from);
    Result result = null;
    try {
      List<String> symbols = candleRepository.findSymbolsWithGaps(from, MIN_GAP_DAYS);
      result = Result.builder()
        .from(from)
        .count(symbols.size())
        .symbols(symbols)
        .finishedAt(clock.instant())
        .tookMillis(System.currentTimeMillis() - begin)
        .build();
      log.info("[빈구간탐색] 완료: {}개, {}ms", symbols.size(), System.currentTimeMillis() - begin);
    } catch (Exception e) {
      log.error("[빈구간탐색] 실패: from={}", from, e);
      result = Result.builder()
        .from(from)
        .count(0)
        .symbols(List.of())
        .finishedAt(clock.instant())
        .tookMillis(System.currentTimeMillis() - begin)
        .error(e.getMessage())
        .build();
    } finally {
      jobState.finish(JOB_NAME, result);
    }
  }
}
