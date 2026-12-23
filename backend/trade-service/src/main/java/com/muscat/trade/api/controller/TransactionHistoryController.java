package com.muscat.trade.api.controller;

import com.muscat.trade.domain.dto.response.TransactionHistoryItem;
import com.muscat.trade.domain.service.TransactionHistoryService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/transactions")
@RequiredArgsConstructor
@Tag(name = "거래 내역", description = "통합 거래 내역 조회 API (매수/매도/배당)")
public class TransactionHistoryController {

  private final TransactionHistoryService transactionHistoryService;

  @Operation(
    summary = "통합 거래 내역 조회",
    description = "매수, 매도, 배당 수령 내역을 시간순으로 통합하여 조회합니다. 배당 내역은 캐싱됩니다."
  )
  @GetMapping("/history")
  public ResponseEntity<List<TransactionHistoryItem>> getTransactionHistory(
    @AuthenticationPrincipal Jwt jwt) {

    return ResponseEntity.ok(transactionHistoryService.history(jwt.getSubject()));
  }
}
