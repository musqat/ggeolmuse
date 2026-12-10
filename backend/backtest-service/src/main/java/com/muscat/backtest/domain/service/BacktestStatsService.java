package com.muscat.backtest.domain.service;

import com.muscat.backtest.domain.dto.response.BacktestStatsResponse;

// 관리자 백테스트 통계(이력 표의 요청 값에서 종목 · 모드를 셈)
public interface BacktestStatsService {

  // 순위마다 돌려주는 개수
  int TOP = 10;

  // 최근 days 일(오늘 포함, 한국 날짜)의 로그인 실행 수와 순위 셋
  BacktestStatsResponse stats(int days);
}
