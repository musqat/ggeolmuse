package com.muscat.user.domain.account.service.support;

import com.muscat.user.domain.account.repository.AccountRepository;
import com.muscat.user.domain.account.repository.AccountRepositoryCustom.LedgerGap;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import lombok.extern.slf4j.Slf4j;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 잔액 = 원장 시작 잔액 + 내역 변화 합을 하루 한 번 대조하고 어긋난 계좌 수를 지표로 내는 작업
 */
@Component
@Slf4j
public class LedgerReconciler {

  public static final String LOCK_NAME = "account-ledger-reconcile";

  private final AccountRepository accountRepository;
  private final AtomicInteger mismatched;

  public LedgerReconciler(AccountRepository accountRepository, MeterRegistry meterRegistry) {
    this.accountRepository = accountRepository;
    this.mismatched = meterRegistry.gauge("account.ledger.mismatch.accounts", new AtomicInteger());
  }

  // 시작 10분 뒤부터 하루마다(재시작해도 지표가 다음 날까지 비지 않게), 파드 하나에서
  @Scheduled(fixedDelayString = "PT24H", initialDelayString = "PT10M")
  @SchedulerLock(name = LOCK_NAME, lockAtMostFor = "30m", lockAtLeastFor = "10m")
  public void scheduledReconcile() {
    reconcile();
  }

  // 어긋난 계좌를 로그에 남기고 그 수를 지표 · 반환값으로
  public int reconcile() {
    List<LedgerGap> gaps = accountRepository.findLedgerGaps();
    gaps.forEach(gap -> log.warn("잔액과 원장 합이 다름: accountId={}, 원화 차이={}, 달러 차이={}",
      gap.accountId(), gap.gapKrw(), gap.gapUsd()));
    mismatched.set(gaps.size());
    return gaps.size();
  }
}
