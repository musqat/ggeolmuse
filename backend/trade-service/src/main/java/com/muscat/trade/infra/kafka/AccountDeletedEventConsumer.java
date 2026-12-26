package com.muscat.trade.infra.kafka;

import com.muscat.messaging.event.AccountDeletedEvent;
import com.muscat.trade.domain.repository.AccountProfitDailyRepository;
import com.muscat.trade.domain.repository.DividendPayoutRepository;
import com.muscat.trade.domain.repository.HoldingsRepository;
import com.muscat.trade.domain.repository.TradeRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.kafka.support.KafkaHeaders;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

// 계좌 삭제 이벤트를 받아 그 계좌의 거래 내역 · 보유 자산 · 배당 내역 · 수익 흐름 저장분을 지움
@Slf4j
@Component
@RequiredArgsConstructor
public class AccountDeletedEventConsumer {

  private final TradeRepository tradeRepository;
  private final HoldingsRepository holdingsRepository;
  private final DividendPayoutRepository dividendPayoutRepository;
  private final AccountProfitDailyRepository accountProfitDailyRepository;
  private final TransactionTemplate transactionTemplate;

  // 계좌 삭제 이벤트 처리(지운 트랜잭션이 커밋된 뒤에만 커밋, 실패하면 Kafka 가 다시 보냄)
  @KafkaListener(
    topics = "user.account.deleted",
    groupId = "${spring.application.name}-account-deleted-consumer",
    containerFactory = "accountDeletedEventKafkaListenerContainerFactory"
  )
  public void handleAccountDeleted(
    @Payload AccountDeletedEvent event,
    @Header(KafkaHeaders.RECEIVED_PARTITION) int partition,
    @Header(KafkaHeaders.OFFSET) long offset,
    Acknowledgment acknowledgment
  ) {
    log.info("계좌 삭제 이벤트 수신: userId={}, accountId={}, accountNumber={}, partition={}, offset={}",
      event.getUserId(), event.getAccountId(), event.getAccountNumber(), partition, offset);

    try {
      transactionTemplate.executeWithoutResult(status -> deleteAccountRows(event.getAccountId()));
      log.info("계좌 삭제 이벤트 처리 완료: userId={}, accountId={}, accountNumber={}",
        event.getUserId(), event.getAccountId(), event.getAccountNumber());
      acknowledgment.acknowledge();

    } catch (Exception ex) {
      log.error("계좌 삭제 이벤트 처리 실패: userId={}, accountId={}, error={}",
        event.getUserId(), event.getAccountId(), ex.getMessage(), ex);

      // Kafka가 재시도
      throw ex;
    }
  }

  // 그 계좌의 거래 내역 · 보유 자산 · 배당 내역 · 수익 흐름 저장분(수익 흐름 저장과 같은 계좌 잠금)
  private void deleteAccountRows(Long accountId) {
    accountProfitDailyRepository.lockAccount(accountId);
    tradeRepository.deleteByAccountId(accountId);
    holdingsRepository.deleteByAccountId(accountId);
    dividendPayoutRepository.deleteByAccountId(accountId);
    accountProfitDailyRepository.deleteByAccountId(accountId);
  }
}
