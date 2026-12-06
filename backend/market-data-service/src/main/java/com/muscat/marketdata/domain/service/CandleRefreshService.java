package com.muscat.marketdata.domain.service;


import com.muscat.marketdata.domain.entity.AdminJobRun;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

// 관리자 캔들 재수집: 지정 종목은 바로 발행, 전체는 실행 기록을 남기고 발행은 뒤로
public interface CandleRefreshService {

  record RefreshResult(int requested, int published, List<String> notFound, LocalDate from, LocalDate to) {
  }

  RefreshResult refresh(List<String> symbols, LocalDate from);

  AdminJobRun refreshAll();

  Optional<AdminJobRun> lastRefreshAll();
}
