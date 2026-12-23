package com.muscat.user.domain.account.service;

import com.muscat.messaging.event.DividendPayoutEvent;
import com.muscat.messaging.event.TradeCompletedEvent;
import com.muscat.user.common.enums.type.TransactionType;
import com.muscat.user.domain.account.entity.DividendSettlement;
import java.math.BigDecimal;
import org.springframework.data.domain.Page;

// 체결 정산 · 배당의 달러 잔액 변경과 원장
public interface AccountLedgerService {

  // Kafka 이벤트 처리
  void processTradeEvent(TradeCompletedEvent event);

  // 배당 몫 목표 금액을 정산 행과 견줘 차이만 반영
  void applyDividendPayout(DividendPayoutEvent event);

  // Trade 서비스 전용: USD 잔고 직접 업데이트
  void updateUsdBalance(Long accountId, Long userId, BigDecimal usdAmount, TransactionType type, String description);

  // 배당 정산 행을 계좌 · 종목 · 배당락일 순으로 쪽마다 (관리자용)
  Page<DividendSettlement> getDividendSettlements(int page, int size);
}
