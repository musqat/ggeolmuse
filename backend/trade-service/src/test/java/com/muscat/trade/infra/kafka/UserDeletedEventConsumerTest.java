package com.muscat.trade.infra.kafka;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import com.muscat.messaging.event.UserDeletedEvent;
import com.muscat.trade.domain.repository.AccountProfitDailyRepository;
import com.muscat.trade.domain.repository.DividendPayoutRepository;
import com.muscat.trade.domain.repository.HoldingsRepository;
import com.muscat.trade.domain.repository.TradeRepository;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionSystemException;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

@ExtendWith(MockitoExtension.class)
@DisplayName("사용자 삭제 이벤트 받기")
class UserDeletedEventConsumerTest {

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

  private UserDeletedEventConsumer consumer;

  @BeforeEach
  void setUp() {
    lenient().when(transactionManager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
    consumer = new UserDeletedEventConsumer(tradeRepository, holdingsRepository, dividendPayoutRepository, accountProfitDailyRepository, new TransactionTemplate(transactionManager));
  }

  private static UserDeletedEvent deleted(String keycloakId) {
    return UserDeletedEvent.builder().keycloakId(keycloakId).build();
  }

  @Test
  @DisplayName("그 사용자의 거래 · 보유 · 배당 몫 · 수익 흐름 저장분을 지우고 커밋한다")
  void deletesUserRowsAndAcks() {
    consumer.handleUserDeleted(deleted("kc-1"), acknowledgment);

    verify(tradeRepository).deleteByUserId("kc-1");
    verify(holdingsRepository).deleteByUserId("kc-1");
    verify(dividendPayoutRepository).deleteByUserId("kc-1");
    verify(accountProfitDailyRepository).deleteByUserId("kc-1");
    verify(acknowledgment).acknowledge();
  }

  @Test
  @DisplayName("그 사용자의 계좌마다 잠근 뒤에 지운다")
  void locksAccountsBeforeDeleting() {
    given(tradeRepository.findAccountIds("kc-1")).willReturn(List.of(3L, 7L));

    consumer.handleUserDeleted(deleted("kc-1"), acknowledgment);

    InOrder order = inOrder(accountProfitDailyRepository, tradeRepository);
    order.verify(accountProfitDailyRepository).lockAccount(3L);
    order.verify(accountProfitDailyRepository).lockAccount(7L);
    order.verify(tradeRepository).deleteByUserId("kc-1");
    order.verify(accountProfitDailyRepository).deleteByUserId("kc-1");
  }

  @ParameterizedTest
  @NullAndEmptySource
  @ValueSource(strings = " ")
  @DisplayName("Keycloak ID 가 비면 지우지 않고 넘긴다")
  void blankId_Skipped(String keycloakId) {
    consumer.handleUserDeleted(deleted(keycloakId), acknowledgment);

    verifyNoInteractions(tradeRepository, holdingsRepository, dividendPayoutRepository, accountProfitDailyRepository);
    verify(acknowledgment).acknowledge();
  }

  @Test
  @DisplayName("지우다 실패하면 커밋하지 않고 예외를 내 재시도 뒤 DLT 로 넘긴다")
  void failure_NotAcked() {
    willThrow(new IllegalStateException("db down")).given(holdingsRepository).deleteByUserId(any());

    assertThatThrownBy(() -> consumer.handleUserDeleted(deleted("kc-1"), acknowledgment))
      .isInstanceOf(IllegalStateException.class);
    verify(acknowledgment, never()).acknowledge();
  }

  @Test
  @DisplayName("지운 트랜잭션이 커밋된 뒤에만 커밋하고, 커밋이 실패하면 커밋하지 않아 Kafka 가 다시 보낸다")
  void acksOnlyAfterDbCommit() {
    consumer.handleUserDeleted(deleted("kc-1"), acknowledgment);

    InOrder order = inOrder(transactionManager, acknowledgment);
    order.verify(transactionManager).commit(any());
    order.verify(acknowledgment).acknowledge();
  }

  @Test
  @DisplayName("DB 커밋이 실패하면 예외가 나고 커밋하지 않는다")
  void commitFails_DoesNotAcknowledge() {
    willThrow(new TransactionSystemException("commit failed")).given(transactionManager).commit(any());

    assertThatThrownBy(() -> consumer.handleUserDeleted(deleted("kc-1"), acknowledgment))
      .isInstanceOf(TransactionSystemException.class);
    verify(tradeRepository).deleteByUserId("kc-1");
    verify(acknowledgment, never()).acknowledge();
  }
}
