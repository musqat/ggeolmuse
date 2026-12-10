package com.muscat.trade.api.controller;

import com.muscat.trade.domain.dto.response.TradeAdminStatsResponse;
import com.muscat.trade.domain.service.TradeAdminStatsService;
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

// 관리자용 거래 통계
@Tag(name = "Trade Stats Admin", description = "거래 통계 (관리자)")
@RestController
@RequestMapping("/api/admin/trade")
@RequiredArgsConstructor
@Validated
public class TradeStatsAdminController {

  // 통계 기간 상한(일)
  public static final int MAX_DAYS = 90;

  private final TradeAdminStatsService tradeAdminStatsService;

  @Operation(summary = "거래 통계",
    description = "최근 며칠(오늘 포함, 한국 날짜)의 완료 체결 수와 많이 거래한 종목(상위 10)을 돌려줍니다.")
  @GetMapping("/stats")
  public ResponseEntity<TradeAdminStatsResponse> stats(
    @Parameter(description = "기간 일수 (1~90)", example = "90")
    @RequestParam(value = "days", defaultValue = "90") @Min(1) @Max(MAX_DAYS) int days
  ) {
    return ResponseEntity.ok(tradeAdminStatsService.stats(days));
  }
}
