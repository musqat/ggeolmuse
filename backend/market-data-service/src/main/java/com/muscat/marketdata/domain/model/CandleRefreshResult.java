package com.muscat.marketdata.domain.model;

import java.time.LocalDate;
import java.util.List;

// 지정 종목 재수집 요청의 결과(요청 수 · 발행 수 · 없는 종목 · 기간)
public record CandleRefreshResult(int requested, int published, List<String> notFound, LocalDate from, LocalDate to) {
}
