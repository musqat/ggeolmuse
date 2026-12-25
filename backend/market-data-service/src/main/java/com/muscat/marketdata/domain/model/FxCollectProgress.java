package com.muscat.marketdata.domain.model;

import com.muscat.marketdata.common.enums.FxCollectMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import lombok.Builder;
import lombok.Getter;
import lombok.extern.jackson.Jacksonized;

// 진행 중이거나 마지막 환율 수집(상태 행이 없으면 기록 테이블의 끝난 시각 · 채운 수만)
@Getter
@Builder(toBuilder = true)
@Jacksonized
public class FxCollectProgress {

  private final FxCollectMode mode;
  private final LocalDateTime startedAt;
  private final LocalDateTime finishedAt;
  private final int total;
  private final int processed;
  private final int filled;
  private final int failed;
  private final LocalDate lastDate;
  private final String stoppedReason;
}
