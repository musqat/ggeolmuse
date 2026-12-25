package com.muscat.marketdata.domain.model;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import lombok.Builder;
import lombok.Getter;
import lombok.extern.jackson.Jacksonized;

// 종목 탐색의 마지막 결과(실패했으면 error)
@Getter
@Builder
@Jacksonized
public class SymbolScanResult {

  private final LocalDate from;
  private final int count;
  private final List<String> symbols;
  private final Instant finishedAt;
  private final long tookMillis;
  private final String error;
}
