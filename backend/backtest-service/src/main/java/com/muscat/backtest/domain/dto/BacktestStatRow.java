package com.muscat.backtest.domain.dto;

import com.muscat.backtest.common.enums.type.BacktestMode;

// 관리자 통계용 이력 한 줄(모드 · 요청 값만, 사용자 칸 없음)
public record BacktestStatRow(BacktestMode backtestMode, String requestParams) {
}
