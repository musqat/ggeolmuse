package com.muscat.user.domain.account.service.support;

import com.muscat.commonlib.idempotency.ExpiredIdempotencyKeys;
import com.muscat.user.domain.account.repository.IdempotencyRecordRepository;
import java.time.Clock;
import java.time.LocalDateTime;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

// 하루 지난 중복 요청 키 지우기(한 시간마다, 파드 하나에서)
@Component
@RequiredArgsConstructor
@Slf4j
public class IdempotencyKeyCleaner {

  public static final String LOCK_NAME = "idempotency-key-cleanup";

  private final IdempotencyRecordRepository repository;
  private final Clock clock;

  @Scheduled(fixedDelayString = "PT1H", initialDelayString = "PT10M")
  @SchedulerLock(name = LOCK_NAME, lockAtMostFor = "10m", lockAtLeastFor = "1m")
  @Transactional
  public void deleteExpired() {
    long deleted = ExpiredIdempotencyKeys.delete(repository, LocalDateTime.now(clock));
    if (deleted > 0) {
      log.info("하루 지난 중복 요청 키 지움: {}건", deleted);
    }
  }
}
