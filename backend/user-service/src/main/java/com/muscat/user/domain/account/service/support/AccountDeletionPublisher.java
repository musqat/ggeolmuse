package com.muscat.user.domain.account.service.support;

import com.muscat.user.domain.account.entity.Account;
import com.muscat.user.domain.account.entity.AccountDeletion;
import com.muscat.user.domain.account.port.AccountEventPort;
import com.muscat.user.domain.account.repository.AccountDeletionRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

// 지운 계좌의 삭제 이벤트를 브로커 확인까지 보내고, 못 보낸 것은 1분마다 다시 보내는 컴포넌트(겹쳐 보내도 trade 는 같은 결과)
@Slf4j
@Component
@RequiredArgsConstructor
public class AccountDeletionPublisher {

  // 보낸 기록을 두는 기간
  static final Duration KEEP_AFTER_DONE = Duration.ofDays(1);

  // 다시 보내기 루프의 잠금(파드 하나만 돎)
  static final String LOCK_NAME = "account-deletion-publish";

  private final AccountDeletionRepository accountDeletionRepository;
  private final AccountEventPort accountEventPort;
  private final Clock clock;

  // 계좌 삭제 트랜잭션 안에서 남기는 기록
  public void record(Account account, String deletionReason) {
    accountDeletionRepository.save(AccountDeletion.of(account, deletionReason, LocalDateTime.now(clock)));
  }

  // 삭제 트랜잭션이 끝난 뒤 바로 한 번(실패하면 로그만, 남은 것은 다시 보내기가 맡음)
  public void publish(Long accountId) {
    accountDeletionRepository.findById(accountId)
      .filter(deletion -> deletion.getEventPublishedAt() == null)
      .ifPresent(this::send);
  }

  // 못 보낸 기록 다시 보내기 · 보낸 지 하루 지난 기록 지우기
  @Scheduled(fixedDelayString = "PT1M", initialDelayString = "PT1M")
  @SchedulerLock(name = LOCK_NAME, lockAtMostFor = "5m", lockAtLeastFor = "10s")
  public void retryPending() {
    accountDeletionRepository.findByEventPublishedAtIsNull().forEach(this::send);
    long purged = accountDeletionRepository.deleteByEventPublishedAtBefore(LocalDateTime.now(clock).minus(KEEP_AFTER_DONE));
    if (purged > 0) {
      log.info("보낸 계좌 삭제 기록 지움: {}건", purged);
    }
  }

  private void send(AccountDeletion deletion) {
    try {
      accountEventPort.publishAccountDeleted(deletion);
      deletion.markEventPublished(LocalDateTime.now(clock));
      accountDeletionRepository.save(deletion);
    } catch (RuntimeException e) {
      log.warn("계좌 삭제 발행 실패 - 다음 다시 보내기에서: accountId={}, error={}", deletion.getAccountId(), e.getMessage());
    }
  }
}
