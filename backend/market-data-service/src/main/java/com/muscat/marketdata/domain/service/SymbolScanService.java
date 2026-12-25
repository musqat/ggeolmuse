package com.muscat.marketdata.domain.service;

import com.muscat.marketdata.common.enums.SymbolScanKind;
import com.muscat.marketdata.domain.model.SymbolScanResult;
import java.time.LocalDate;

// 일봉에 문제가 있는 종목 탐색(몇 분 걸려 게이트웨이 30초 제한 밖 백그라운드 실행, 진행 중 · 마지막 결과는 파드 사이 공유)
public interface SymbolScanService {

  boolean isRunning(SymbolScanKind kind);

  SymbolScanResult getLast(SymbolScanKind kind);

  /** 이미 돌고 있으면 false(GAPS 는 from 이 없으면 최근 2년) */
  boolean start(SymbolScanKind kind, LocalDate from);
}
