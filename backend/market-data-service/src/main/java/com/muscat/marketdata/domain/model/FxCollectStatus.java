package com.muscat.marketdata.domain.model;

import java.time.LocalDate;
import java.util.List;

// 환율의 빈 날 수 · 최근 빈 날 · 수집 진행
public record FxCollectStatus(int missingCount, List<LocalDate> missingDates, boolean running, FxCollectProgress progress) {
}
