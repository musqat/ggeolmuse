package com.muscat.marketdata.datasource.common;

// 공급원에 종목이 없음(야후 404, 상장폐지 · 티커 변경)
public class SymbolNotFoundException extends RuntimeException {

  public SymbolNotFoundException(String symbol) {
    super("공급원에 종목이 없음: " + symbol);
  }
}
