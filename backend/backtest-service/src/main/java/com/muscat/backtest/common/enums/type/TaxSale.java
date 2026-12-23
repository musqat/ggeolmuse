package com.muscat.backtest.common.enums.type;


// 양도세 낼 현금이 모자랄 때 처리(단일 종목)
public enum TaxSale {
  NONE,  // 현금이 생길 때 냄
  SELL;  // 그 날짜 종가에 모자란 만큼 팔아 냄

  // 모자라면 파는지(비우면 팔지 않음)
  public static boolean sells(TaxSale taxSale) {
    return taxSale == SELL;
  }
}
