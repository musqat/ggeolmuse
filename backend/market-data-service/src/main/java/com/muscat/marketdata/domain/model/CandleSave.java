package com.muscat.marketdata.domain.model;

// 캔들 저장 결과(count 는 받은 봉 수, 저장하지 않았으면 0)
public record CandleSave(Outcome outcome, int count) {

  public enum Outcome {
    SAVED,
    // 공급원에 종목이 없거나 일봉이 빔
    EMPTY,
    // 저장하지 않고 배당까지 전 기간 재수집을 요청
    RESYNC_REQUESTED,
    SOURCE_FAILED,
    STORE_FAILED
  }

  public static CandleSave saved(int count) {
    return new CandleSave(Outcome.SAVED, count);
  }

  public static CandleSave notSaved(Outcome outcome) {
    return new CandleSave(outcome, 0);
  }

  public boolean isSaved() {
    return outcome == Outcome.SAVED;
  }
}
