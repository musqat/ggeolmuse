package com.muscat.backtest.api.controller;

import com.muscat.backtest.common.metrics.BacktestMetrics;
import com.muscat.backtest.domain.dto.request.MaSensitivityRequest;
import com.muscat.backtest.domain.dto.response.MaSensitivityResponse;
import com.muscat.backtest.domain.service.MaSensitivityService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/analysis")
@RequiredArgsConstructor
@Tag(name = "백테스트 분석", description = "투자 전략 백테스팅 및 성과 분석 API")
public class MaSensitivityController {

  private final MaSensitivityService maSensitivityService;
  private final BacktestMetrics backtestMetrics;

  @Operation(
    summary = "이동평균 교차 기간 민감도 격자",
    description = "짧은 · 긴 기간 후보(각 6개까지)마다 같은 설정으로 이동평균 교차를 실행해 칸마다 수익률 · 낙폭 · 샤프 · 순위를 냅니다. 로그인한 요청만 받고 이력에는 남기지 않습니다"
  )
  @PostMapping("/strategy/ma-cross/sensitivity")
  public ResponseEntity<MaSensitivityResponse> sensitivity(@Valid @RequestBody MaSensitivityRequest request) {
    return ResponseEntity.ok(backtestMetrics.record("ma_sensitivity", () -> maSensitivityService.run(request)));
  }
}
