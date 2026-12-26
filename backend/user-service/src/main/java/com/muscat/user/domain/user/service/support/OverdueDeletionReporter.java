package com.muscat.user.domain.user.service.support;

import com.muscat.user.domain.account.repository.AccountDeletionRepository;
import com.muscat.user.domain.user.repository.UserDeletionRepository;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Tags;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.concurrent.atomic.AtomicLong;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

// 오래 끝나지 않은 탈퇴 정리 · 계좌 삭제 이벤트의 수를 지표로 내는 컴포넌트
@Component
public class OverdueDeletionReporter {

  // 삭제한 지 이만큼 지난 기록부터 셈
  static final Duration REPORT_AFTER = Duration.ofHours(1);

  private final UserDeletionRepository userDeletionRepository;
  private final AccountDeletionRepository accountDeletionRepository;
  private final Clock clock;
  private final AtomicLong overdueUsers;
  private final AtomicLong overdueAccounts;

  public OverdueDeletionReporter(UserDeletionRepository userDeletionRepository,
                                 AccountDeletionRepository accountDeletionRepository,
                                 MeterRegistry meterRegistry, Clock clock) {
    this.userDeletionRepository = userDeletionRepository;
    this.accountDeletionRepository = accountDeletionRepository;
    this.clock = clock;
    this.overdueUsers = meterRegistry.gauge("user.deletions.overdue", Tags.of("target", "user"), new AtomicLong());
    this.overdueAccounts = meterRegistry.gauge("user.deletions.overdue", Tags.of("target", "account"), new AtomicLong());
  }

  // 지표가 파드마다 따로라 잠금 없이 모든 파드에서
  @Scheduled(fixedDelayString = "PT1M", initialDelayString = "PT1M")
  public void report() {
    LocalDateTime cutoff = LocalDateTime.now(clock).minus(REPORT_AFTER);
    overdueUsers.set(userDeletionRepository.findByEventPublishedAtIsNullOrKeycloakDeletedAtIsNull().stream()
      .filter(deletion -> deletion.getDeletedAt().isBefore(cutoff)).count());
    overdueAccounts.set(accountDeletionRepository.findByEventPublishedAtIsNull().stream()
      .filter(deletion -> deletion.getDeletedAt().isBefore(cutoff)).count());
  }
}
