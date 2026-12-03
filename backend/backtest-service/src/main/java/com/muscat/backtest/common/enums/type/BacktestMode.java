package com.muscat.backtest.common.enums.type;

// 이력에 남기는 백테스트 모드(화면의 모드 고르기와 같은 묶음)
public enum BacktestMode {
  SIMPLE,               // 단순 일시 매수
  DCA,                  // 적립식
  CONDITIONAL_PURCHASE, // 조건부 매수
  MA_CROSS,             // 이동평균 교차
  MA_BAND,              // 이동평균 밴드
  PORTFOLIO,            // 포트폴리오
  SYMBOL_COMPARISON,    // 종목 비교
  STRATEGY_COMPARISON   // 전략 비교
}
