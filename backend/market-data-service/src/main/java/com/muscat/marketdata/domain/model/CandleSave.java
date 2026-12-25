package com.muscat.marketdata.domain.model;

import com.muscat.marketdata.common.enums.CandleSaveOutcome;

// 캔들 저장 결과(count 는 받은 봉 수, 저장하지 않았으면 0)
public record CandleSave(CandleSaveOutcome outcome, int count) {

  public static CandleSave saved(int count) {
    return new CandleSave(CandleSaveOutcome.SAVED, count);
  }

  public static CandleSave notSaved(CandleSaveOutcome outcome) {
    return new CandleSave(outcome, 0);
  }

  public boolean isSaved() {
    return outcome == CandleSaveOutcome.SAVED;
  }
}
