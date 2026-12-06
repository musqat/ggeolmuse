package com.muscat.marketdata.domain.service;


import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import lombok.Builder;
import lombok.Getter;
import lombok.extern.jackson.Jacksonized;

// 분할 계수가 기록된 종목 탐색(몇 분 걸려 게이트웨이 30초 제한 밖 백그라운드 실행, 진행 중 · 마지막 결과는 파드 사이 공유)
public interface UnadjustedScanService {

  @Getter
  @Builder
  @Jacksonized
  class Result {
    private final LocalDate from;
    private final int count;
    private final List<String> symbols;
    private final Instant finishedAt;
    private final long tookMillis;
    private final String error;
  }

  boolean isRunning();

  Result getLast();

  boolean start(LocalDate from);

  void scan(LocalDate from);
}
