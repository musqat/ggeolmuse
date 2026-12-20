package com.muscat.user.infra.kafka;

import static com.muscat.user.infra.kafka.KafkaSends.failed;
import static com.muscat.user.infra.kafka.KafkaSends.sent;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import com.muscat.messaging.event.AccountDeletedEvent;
import com.muscat.user.common.enums.response.UserResponse;
import com.muscat.user.common.exception.UserException;
import com.muscat.user.domain.account.entity.Account;
import com.muscat.user.domain.account.entity.AccountDeletion;
import com.muscat.user.domain.user.entity.User;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@DisplayName("계좌 삭제 발행")
class AccountEventProducerTest {

  // trade-service 가 이 토픽을 읽어 그 계좌의 거래 · 보유 삭제
  private static final String DELETED_TOPIC = "user.account.deleted";

  @SuppressWarnings("unchecked")
  private final KafkaTemplate<String, AccountDeletedEvent> deletedTemplate = mock(KafkaTemplate.class);

  private final AccountEventProducer producer = new AccountEventProducer(deletedTemplate);

  private final Account account = Account.builder().id(3L).accountNumber("100-1").accountName("연습")
    .user(User.builder().id(7L).build())
    .balanceKrw(new BigDecimal("150000")).balanceUsd(new BigDecimal("12.50")).build();

  @Test
  @DisplayName("계좌 삭제는 trade 가 읽는 토픽으로 사용자 id 를 키로 보낸다")
  void deleted() {
    given(deletedTemplate.send(anyString(), anyString(), any())).willReturn(sent(DELETED_TOPIC));

    producer.publishAccountDeleted(account, "사용자 탈퇴");

    ArgumentCaptor<AccountDeletedEvent> sent = ArgumentCaptor.forClass(AccountDeletedEvent.class);
    verify(deletedTemplate).send(eq(DELETED_TOPIC), eq("7"), sent.capture());
    assertThat(sent.getValue().getEventType()).isEqualTo("ACCOUNT_DELETED");
    assertThat(sent.getValue().getAccountId()).isEqualTo(3L);
    assertThat(sent.getValue().getAccountName()).isEqualTo("연습");
    assertThat(sent.getValue().getDeletionReason()).isEqualTo("사용자 탈퇴");
  }

  @Test
  @DisplayName("트랜잭션 안이면 커밋 뒤에 보낸다")
  void deleted_InTransaction_SendsOnlyAfterCommit() {
    given(deletedTemplate.send(anyString(), anyString(), any())).willReturn(sent(DELETED_TOPIC));
    TransactionSynchronizationManager.initSynchronization();
    try {
      producer.publishAccountDeleted(account, "사용자 탈퇴");
      verify(deletedTemplate, never()).send(anyString(), anyString(), any());

      TransactionSynchronizationManager.getSynchronizations().forEach(TransactionSynchronization::afterCommit);

      verify(deletedTemplate).send(eq(DELETED_TOPIC), eq("7"), any());
    } finally {
      TransactionSynchronizationManager.clearSynchronization();
    }
  }

  @Test
  @DisplayName("트랜잭션이 롤백되면 보내지 않는다")
  void deleted_RolledBack_NeverSends() {
    given(deletedTemplate.send(anyString(), anyString(), any())).willReturn(sent(DELETED_TOPIC));
    TransactionSynchronizationManager.initSynchronization();
    try {
      producer.publishAccountDeleted(account, "사용자 탈퇴");

      TransactionSynchronizationManager.getSynchronizations()
        .forEach(s -> s.afterCompletion(TransactionSynchronization.STATUS_ROLLED_BACK));

      verify(deletedTemplate, never()).send(anyString(), anyString(), any());
    } finally {
      TransactionSynchronizationManager.clearSynchronization();
    }
  }

  @Test
  @DisplayName("커밋 뒤 전송이 바로 실패해도 이미 끝난 삭제라 예외를 내지 않는다")
  void deleted_SendThrowsAfterCommit_DoesNotThrow() {
    given(deletedTemplate.send(anyString(), anyString(), any())).willThrow(new IllegalStateException("metadata timeout"));
    TransactionSynchronizationManager.initSynchronization();
    try {
      producer.publishAccountDeleted(account, "사용자 탈퇴");

      assertThatCode(() -> TransactionSynchronizationManager.getSynchronizations()
        .forEach(TransactionSynchronization::afterCommit)).doesNotThrowAnyException();
    } finally {
      TransactionSynchronizationManager.clearSynchronization();
    }
  }

  @Test
  @DisplayName("브로커가 받지 못해도 호출한 쪽에 예외를 내지 않는다")
  void sendFails_DoesNotThrow() {
    given(deletedTemplate.send(anyString(), anyString(), any())).willReturn(failed());

    assertThatCode(() -> producer.publishAccountDeleted(account, "x")).doesNotThrowAnyException();
  }

  @Test
  @DisplayName("남긴 삭제 기록은 사용자 id 를 키로 보내고 브로커 확인까지 기다린다")
  void deletionRecord_SentAndWaited() {
    given(deletedTemplate.send(anyString(), anyString(), any())).willReturn(sent(DELETED_TOPIC));

    producer.publishAccountDeleted(AccountDeletion.of(account, "사용자 요청", LocalDateTime.of(2026, 12, 20, 9, 0)));

    ArgumentCaptor<AccountDeletedEvent> sent = ArgumentCaptor.forClass(AccountDeletedEvent.class);
    verify(deletedTemplate).send(eq(DELETED_TOPIC), eq("7"), sent.capture());
    assertThat(sent.getValue().getAccountId()).isEqualTo(3L);
    assertThat(sent.getValue().getAccountNumber()).isEqualTo(account.getAccountNumber());
    assertThat(sent.getValue().getDeletionReason()).isEqualTo("사용자 요청");
  }

  @Test
  @DisplayName("남긴 삭제 기록을 브로커가 받지 못하면 예외로 알린다(다시 보내기가 기록을 남김)")
  void deletionRecord_SendFails_Throws() {
    given(deletedTemplate.send(anyString(), anyString(), any())).willReturn(failed());

    assertThatThrownBy(() -> producer.publishAccountDeleted(AccountDeletion.of(account, "x", LocalDateTime.of(2026, 12, 20, 9, 0))))
      .isInstanceOf(UserException.class)
      .hasMessage(UserResponse.EVENT_PUBLISH_FAILED.getMessage());
  }
}
