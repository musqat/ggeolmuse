package com.muscat.trade.infra.kafka;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import com.muscat.messaging.event.AccountDeletedEvent;
import com.muscat.trade.domain.repository.AccountProfitDailyRepository;
import com.muscat.trade.domain.repository.DividendPayoutRepository;
import com.muscat.trade.domain.repository.HoldingsRepository;
import com.muscat.trade.domain.repository.TradeRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionSystemException;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

@ExtendWith(MockitoExtension.class)
@DisplayName("AccountDeletedEventConsumer 단위 테스트")
class AccountDeletedEventConsumerTest {

  private static final long ACCOUNT_ID = 7L;

  @Mock
  private TradeRepository tradeRepository;

  @Mock
  private HoldingsRepository holdingsRepository;

  @Mock
  private DividendPayoutRepository dividendPayoutRepository;

  @Mock
  private AccountProfitDailyRepository accountProfitDailyRepository;

  @Mock
  private Acknowledgment acknowledgment;

  @Mock
  private PlatformTransactionManager transactionManager;

  private AccountDeletedEventConsumer consumer;

  @BeforeEach
  void setUp() {
    lenient().when(transactionManager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
    consumer = new AccountDeletedEventConsumer(tradeRepository, holdingsRepository, dividendPayoutRepository, accountProfitDailyRepository, new TransactionTemplate(transactionManager));
  }

  private static AccountDeletedEvent event() {
    return AccountDeletedEvent.builder().userId("1").accountId(ACCOUNT_ID).accountNumber("100-0007").deletionReason("회원 탈퇴").build();
  }

  @Test
  @DisplayName("계좌의 거래 · 보유 · 배당 몫 · 수익 흐름 저장분을 지우고 커밋한다")
  void handle_DeletesTradesHoldingsDividendsProfitFlow() {
    consumer.handleAccountDeleted(event(), 0, 0L, acknowledgment);

    verify(tradeRepository).deleteByAccountId(ACCOUNT_ID);
    verify(holdingsRepository).deleteByAccountId(ACCOUNT_ID);
    verify(dividendPayoutRepository).deleteByAccountId(ACCOUNT_ID);
    verify(accountProfitDailyRepository).deleteByAccountId(ACCOUNT_ID);
    verify(acknowledgment).acknowledge();
  }

  @Test
  @DisplayName("수익 흐름 저장과 같은 계좌 잠금을 먼저 잡고 지운다")
  void handle_LocksAccountBeforeDelete() {
    consumer.handleAccountDeleted(event(), 0, 0L, acknowledgment);

    InOrder order = inOrder(accountProfitDailyRepository, tradeRepository);
    order.verify(accountProfitDailyRepository).lockAccount(ACCOUNT_ID);
    order.verify(tradeRepository).deleteByAccountId(ACCOUNT_ID);
    order.verify(accountProfitDailyRepository).deleteByAccountId(ACCOUNT_ID);
  }

  @Test
  @DisplayName("지우다 실패하면 커밋하지 않고 예외가 나서 Kafka 가 재시도한다")
  void handle_Failure_DoesNotAcknowledge() {
    willThrow(new IllegalStateException("db down")).given(dividendPayoutRepository).deleteByAccountId(ACCOUNT_ID);

    assertThatThrownBy(() -> consumer.handleAccountDeleted(event(), 0, 0L, acknowledgment))
      .isInstanceOf(IllegalStateException.class);
    verify(acknowledgment, never()).acknowledge();
  }

  @Test
  @DisplayName("지운 트랜잭션이 커밋된 뒤에만 커밋하고, 커밋이 실패하면 커밋하지 않아 Kafka 가 다시 보낸다")
  void acksOnlyAfterDbCommit() {
    consumer.handleAccountDeleted(event(), 0, 0L, acknowledgment);

    InOrder order = inOrder(transactionManager, acknowledgment);
    order.verify(transactionManager).commit(any());
    order.verify(acknowledgment).acknowledge();
  }

  @Test
  @DisplayName("DB 커밋이 실패하면 예외가 나고 커밋하지 않는다")
  void commitFails_DoesNotAcknowledge() {
    willThrow(new TransactionSystemException("commit failed")).given(transactionManager).commit(any());

    assertThatThrownBy(() -> consumer.handleAccountDeleted(event(), 0, 0L, acknowledgment))
      .isInstanceOf(TransactionSystemException.class);
    verify(tradeRepository).deleteByAccountId(ACCOUNT_ID);
    verify(acknowledgment, never()).acknowledge();
  }
}
