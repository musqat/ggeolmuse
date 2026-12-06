package com.muscat.marketdata.domain.service;


import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import lombok.Builder;
import lombok.Getter;
import lombok.extern.jackson.Jacksonized;

// 관리자 환율 수집(빠진 날 채우기 · 전체 받기, 최근 날부터, 백그라운드로 하나만 실행 · 진행과 마지막 결과는 파드 사이 공유)
public interface FxCollectionService {

  enum Mode {MISSING, ALL}

  // 진행 중이거나 마지막 실행(상태 행이 없으면 기록 테이블의 끝난 시각 · 채운 수만)
  @Getter
  @Builder(toBuilder = true)
  @Jacksonized
  class Progress {
    private final Mode mode;
    private final LocalDateTime startedAt;
    private final LocalDateTime finishedAt;
    private final int total;
    private final int processed;
    private final int filled;
    private final int failed;
    private final LocalDate lastDate;
    private final String stoppedReason;
  }

  // 빈 날 수 · 최근 빈 날 · 진행
  record Status(int missingCount, List<LocalDate> missingDates, boolean running, Progress progress) {
  }

  boolean start(Mode mode);

  void collect(Mode mode);

  boolean isRunning();

  Progress lastProgress();

  Status status();
}
