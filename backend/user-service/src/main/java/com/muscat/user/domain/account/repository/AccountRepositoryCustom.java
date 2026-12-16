package com.muscat.user.domain.account.repository;

import com.muscat.user.domain.account.entity.Account;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

public interface AccountRepositoryCustom {

  // JOIN FETCH로 User와 함께 Account 조회 - N+1 문제 방지
  List<Account> findByUserIdWithUser(Long userId);

  // 계좌 ID와 사용자 ID로 조회
  Optional<Account> findByIdAndUserId(Long accountId, Long userId);

  // 사용자 ID와 계좌명으로 중복 확인
  boolean existsByUserIdAndAccountName(Long userId, String accountName);

  // 락을 걸고 계좌 조회 (사용자 ID와 계좌 ID로)
  Optional<Account> findByIdAndUserIdWithLock(Long accountId, Long userId);

  // 락을 걸고 계좌 조회 (계좌 ID만으로)
  Optional<Account> findByIdWithLock(Long accountId);

  // 사용자의 계좌를 ID 순으로 모두 행 잠금한 뒤 DB 값으로 다시 채운 계좌
  List<Account> findByUserIdWithLock(Long userId);

  // 잔액 − 원장 시작 잔액 − 내역 변화 합이 0 이 아닌 계좌와 원화 · 달러 차이(id 순)
  List<LedgerGap> findLedgerGaps();

  // 원장과 잔액이 어긋난 계좌 한 줄
  record LedgerGap(Long accountId, BigDecimal gapKrw, BigDecimal gapUsd) {
  }

}
