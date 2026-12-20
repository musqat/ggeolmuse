package com.muscat.user.infra.kafka;

import com.muscat.messaging.event.AccountDeletedEvent;
import com.muscat.messaging.kafka.EventPublishing;
import com.muscat.user.common.enums.response.UserResponse;
import com.muscat.user.common.exception.UserException;
import com.muscat.user.domain.account.entity.Account;
import com.muscat.user.domain.account.entity.AccountDeletion;
import com.muscat.user.domain.account.port.AccountEventPort;
import java.time.Duration;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;

// 계좌 삭제 이벤트 발행
@Slf4j
@Component
@RequiredArgsConstructor
public class AccountEventProducer implements AccountEventPort {

  private static final String ACCOUNT_DELETED_TOPIC = "user.account.deleted";

  // 브로커 확인을 기다리는 시간(프로듀서의 브로커 찾기 상한과 같게)
  private static final Duration SEND_TIMEOUT = Duration.ofSeconds(5);

  private final KafkaTemplate<String, AccountDeletedEvent> accountDeletedKafkaTemplate;

  @Override
  public void publishAccountDeleted(Account account, String deletionReason) {
    AccountDeletedEvent event = AccountDeletedEvent.builder()
      .userId(String.valueOf(account.getUser().getId()))
      .accountId(account.getId())
      .accountNumber(account.getAccountNumber())
      .accountName(account.getAccountName())
      .deletionReason(deletionReason)
      .build();
    EventPublishing.stamp(event, "ACCOUNT_DELETED", "user-service");

    log.info("계좌 삭제 이벤트 발행 중: accountId={}, accountNumber={}, userId={}",
      account.getId(), account.getAccountNumber(), account.getUser().getId());

    // 커밋 뒤 전송(롤백되면 trade 가 거래 · 보유를 지우지 않게), 이벤트는 엔티티가 살아 있는 지금 생성
    EventPublishing.sendAfterCommit(accountDeletedKafkaTemplate, ACCOUNT_DELETED_TOPIC, event.getUserId(), event);
  }

  @Override
  public void publishAccountDeleted(AccountDeletion deletion) {
    AccountDeletedEvent event = AccountDeletedEvent.builder()
      .userId(String.valueOf(deletion.getUserId()))
      .accountId(deletion.getAccountId())
      .accountNumber(deletion.getAccountNumber())
      .accountName(deletion.getAccountName())
      .deletionReason(deletion.getDeletionReason())
      .build();
    EventPublishing.stamp(event, "ACCOUNT_DELETED", "user-service");

    EventPublishing.sendAndWait(accountDeletedKafkaTemplate, ACCOUNT_DELETED_TOPIC, event.getUserId(), event, SEND_TIMEOUT,
      e -> new UserException(UserResponse.EVENT_PUBLISH_FAILED, e));
    log.info("계좌 삭제 발행: accountId={}, userId={}", deletion.getAccountId(), deletion.getUserId());
  }
}
