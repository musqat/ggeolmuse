package com.muscat.marketdata.common.enums;

// 캔들 저장이 끝난 모양
public enum CandleSaveOutcome {
  SAVED,
  // 공급원에 종목이 없거나 일봉이 빔
  EMPTY,
  // 저장하지 않고 배당까지 전 기간 재수집을 요청
  RESYNC_REQUESTED,
  SOURCE_FAILED,
  STORE_FAILED
}
