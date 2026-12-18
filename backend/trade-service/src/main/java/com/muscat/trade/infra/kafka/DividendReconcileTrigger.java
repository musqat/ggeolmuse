package com.muscat.trade.infra.kafka;

import com.muscat.trade.common.enums.type.TradeStatus;
import com.muscat.trade.domain.entity.Trade;
import com.muscat.trade.domain.event.TradeCancelledEvent;
import com.muscat.trade.domain.event.TradeConfirmedEvent;
import com.muscat.trade.domain.event.TradeSavedEvent;
import com.muscat.trade.domain.port.DividendReconcilePort;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

// 체결 · 완료 · 취소가 커밋되면 그 계좌 · 종목의 배당 몫 재계산 요청(거래 응답이 브로커를 기다리지 않게 실행기에서)
@Slf4j
@Component
public class DividendReconcileTrigger {

  private final DividendReconcilePort dividendReconcilePort;
  private final Executor executor;

  public DividendReconcileTrigger(DividendReconcilePort dividendReconcilePort,
                                  @Qualifier("applicationTaskExecutor") Executor executor) {
    this.dividendReconcilePort = dividendReconcilePort;
    this.executor = executor;
  }

  @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
  public void onTradeSaved(TradeSavedEvent event) {
    Trade trade = event.trade();
    // 대기 매수는 보유가 그대로라 완료할 때 요청
    if (trade.getStatus() == TradeStatus.PENDING) {
      return;
    }
    request(trade.getUserId(), trade.getAccountId(), trade.getSymbol());
  }

  @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
  public void onTradeCancelled(TradeCancelledEvent event) {
    request(event.userId(), event.accountId(), event.symbol());
  }

  @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
  public void onTradeConfirmed(TradeConfirmedEvent event) {
    request(event.userId(), event.accountId(), event.symbol());
  }

  // 못 보낸 요청은 관리자 미리 보기의 불일치로 잡히고 백필로 맞춤
  private void request(String userId, Long accountId, String symbol) {
    try {
      executor.execute(() -> send(userId, accountId, symbol));
    } catch (RejectedExecutionException e) {
      log.warn("배당 몫 재계산 요청을 실행기가 받지 못함: accountId={}, symbol={}", accountId, symbol);
    }
  }

  private void send(String userId, Long accountId, String symbol) {
    try {
      dividendReconcilePort.request(userId, accountId, symbol);
    } catch (RuntimeException e) {
      log.warn("배당 몫 재계산 요청 실패: accountId={}, symbol={}, error={}", accountId, symbol, e.getMessage());
    }
  }
}
