package com.muscat.trade.common.constants;

// 체결 · 보유 계산과 컬럼이 함께 쓰는 소수 자리
public final class TradeScales {

  // 체결 · 보유 수량
  public static final int QUANTITY = 6;
  // 저장하는 체결가(직접 입력 가격 · 분할로 나눈 가격까지)
  public static final int PRICE = 6;
  // 슬리피지를 반영한 체결가
  public static final int EXECUTION_PRICE = 2;
  // 평균 매수가
  public static final int AVG_PRICE = 2;
  // 주식 분할 비율
  public static final int SPLIT_RATIO = 8;
  // 보유에서 판 비율
  public static final int SELL_RATIO = 6;
  // 주당 배당
  public static final int DIVIDEND_PER_SHARE = 6;

  private TradeScales() {
  }
}
