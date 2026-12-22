package com.muscat.marketdata.common.enums;

// 종목을 비활성으로 돌린 까닭(V22, 되살리기 · 관리자 화면이 가름)
public enum InactiveReason {
  // 상장 목록에서 빠져 상장폐지
  DELISTED,
  // 공급원 일봉이 오래 비어 내림(08:00 되살리기 대상 아님, 최근 일봉이 들어오면 되살림)
  NO_CANDLES,
  // 관리자가 지움(08:00 되살리기 대상 아님)
  ADMIN_DELETED,
  // 이름 · 기호 규칙에 걸린 보통주 · ETF 아닌 종목
  NAME_RULE,
  // 첫 수집 때 평균 거래량이 기준 아래인 ETF
  LOW_VOLUME
}
