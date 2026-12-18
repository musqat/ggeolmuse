package com.muscat.marketdata.domain.dto.admin;

// 관리자 종목 목록의 탭(상장 · 상장폐지 · 제외)
public enum AssetListStatus {
  // 상장 중
  LISTED,
  // 상장폐지일이 있는 비활성
  DELISTED,
  // 상장폐지일 없이 비활성(우선주 · 워런트처럼 목록에서 거른 종목 · 거래량이 적은 ETF)
  EXCLUDED
}
