package com.muscat.backtest.api.controller;

import com.muscat.backtest.domain.dto.response.BacktestStatsResponse;
import com.muscat.backtest.domain.service.BacktestStatsService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

// 관리자용 백테스트 통계
@Tag(name = "Backtest Admin", description = "백테스트 통계 (관리자)")
@RestController
@RequestMapping("/api/admin/backtest")
@RequiredArgsConstructor
@Validated
public class BacktestAdminController {

  // 통계 기간 상한(일)
  public static final int MAX_DAYS = 90;

  private final BacktestStatsService backtestStatsService;

  @Operation(summary = "백테스트 통계",
    description = "최근 며칠(오늘 포함, 한국 날짜)의 로그인 실행 수와 많이 돌린 종목 · 모드 · 모드별 종목 순위(각 상위 10)를 돌려줍니다.")
  @GetMapping("/stats")
  public ResponseEntity<BacktestStatsResponse> stats(
    @Parameter(description = "기간 일수 (1~90)", example = "90")
    @RequestParam(value = "days", defaultValue = "90") @Min(1) @Max(MAX_DAYS) int days
  ) {
    return ResponseEntity.ok(backtestStatsService.stats(days));
  }
}
