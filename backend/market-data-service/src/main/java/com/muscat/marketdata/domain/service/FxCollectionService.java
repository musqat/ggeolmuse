package com.muscat.marketdata.domain.service;


import com.muscat.marketdata.common.enums.FxCollectMode;
import com.muscat.marketdata.domain.model.FxCollectProgress;
import com.muscat.marketdata.domain.model.FxCollectStatus;

// 관리자 환율 수집(빠진 날 채우기 · 전체 받기, 최근 날부터, 백그라운드로 하나만 실행 · 진행과 마지막 결과는 파드 사이 공유)
public interface FxCollectionService {

  /** 이미 돌고 있으면 false */
  boolean start(FxCollectMode mode);

  boolean isRunning();

  FxCollectProgress lastProgress();

  FxCollectStatus status();
}
