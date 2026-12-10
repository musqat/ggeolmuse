package com.muscat.trade.domain.service;

import com.muscat.trade.domain.dto.response.TradeAdminStatsResponse;

// 관리자 거래 통계(완료 체결만 셈)
public interface TradeAdminStatsService {

  // 순위에 돌려주는 개수
  int TOP = 10;

  // 최근 days 일(오늘 포함, 한국 날짜)의 체결 수와 많이 거래한 종목
  TradeAdminStatsResponse stats(int days);
}
