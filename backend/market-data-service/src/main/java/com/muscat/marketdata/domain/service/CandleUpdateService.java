package com.muscat.marketdata.domain.service;

import com.muscat.marketdata.domain.model.CandleSave;
import java.time.LocalDate;

// 캔들 · 배당 저장(배당은 저장한 개수 반환)
public interface CandleUpdateService {

  CandleSave saveCandles(String symbol, LocalDate from, LocalDate to);

  int saveDividends(String symbol, LocalDate from, LocalDate to);

  // 저장한 캔들 · 배당 개수의 합(캔들을 저장하지 않았으면 배당도 받지 않음)
  int saveBoth(String symbol, LocalDate from, LocalDate to);
}
