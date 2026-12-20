package com.muscat.user.domain.account.repository;

import com.muscat.user.domain.account.entity.AccountDeletion;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.transaction.annotation.Transactional;

public interface AccountDeletionRepository extends JpaRepository<AccountDeletion, Long> {

  // 이벤트를 못 보낸 기록
  List<AccountDeletion> findByEventPublishedAtIsNull();

  // cutoff 전에 보낸 기록 지우기
  @Transactional
  long deleteByEventPublishedAtBefore(LocalDateTime cutoff);
}
