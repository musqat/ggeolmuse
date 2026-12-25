package com.muscat.marketdata.domain.service.impl;

import com.muscat.marketdata.common.enums.SymbolScanKind;
import com.muscat.marketdata.domain.model.SymbolScanResult;
import com.muscat.marketdata.domain.repository.CandleRepository;
import com.muscat.marketdata.domain.service.SymbolScanService;
import com.muscat.marketdata.domain.service.support.AdminJobState;
import com.muscat.marketdata.domain.service.support.AdminJobs;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

// 분할 · 일봉 빈 구간 종목 탐색
@Slf4j
@Service
@RequiredArgsConstructor
public class SymbolScanServiceImpl implements SymbolScanService {

  // 두 일봉 사이가 이 일수를 넘으면 빈 구간(가장 긴 연휴도 4 ~ 5일)
  static final int MIN_GAP_DAYS = 20;
  private static final int DEFAULT_GAP_YEARS = 2;

  private final CandleRepository candleRepository;
  private final AdminJobs jobs;
  private final AdminJobState jobState;
  private final Clock clock;

  @Override
  public boolean isRunning(SymbolScanKind kind) {
    return jobState.isRunning(jobName(kind));
  }

  @Override
  public SymbolScanResult getLast(SymbolScanKind kind) {
    return jobState.detail(jobName(kind), SymbolScanResult.class).orElse(null);
  }

  @Override
  public boolean start(SymbolScanKind kind, LocalDate from) {
    LocalDate start = from == null && kind == SymbolScanKind.GAPS ? LocalDate.now(clock).minusYears(DEFAULT_GAP_YEARS) : from;
    return jobs.start(jobName(kind), () -> scan(kind, start));
  }

  // 실패하면 빈 목록과 오류 문구
  private SymbolScanResult scan(SymbolScanKind kind, LocalDate from) {
    long begin = System.currentTimeMillis();
    log.info("[종목탐색] 시작: 종류={}, from={}", kind, from);
    SymbolScanResult.SymbolScanResultBuilder result = SymbolScanResult.builder().from(from);
    try {
      List<String> symbols = find(kind, from);
      result.count(symbols.size()).symbols(symbols);
      log.info("[종목탐색] 완료: 종류={}, {}개, {}ms", kind, symbols.size(), System.currentTimeMillis() - begin);
    } catch (Exception e) {
      log.error("[종목탐색] 실패: 종류={}, from={}", kind, from, e);
      result.symbols(List.of()).error(e.getMessage());
    }
    return result.finishedAt(clock.instant()).tookMillis(System.currentTimeMillis() - begin).build();
  }

  private List<String> find(SymbolScanKind kind, LocalDate from) {
    return switch (kind) {
      case SPLITS -> candleRepository.findSymbolsWithSplits(from);
      case GAPS -> candleRepository.findSymbolsWithGaps(from, MIN_GAP_DAYS);
    };
  }

  // 상태 테이블의 행 이름
  static String jobName(SymbolScanKind kind) {
    return switch (kind) {
      case SPLITS -> "unadjusted-scan";
      case GAPS -> "candle-gap-scan";
    };
  }
}
