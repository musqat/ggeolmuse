package com.muscat.trade.domain.repository.impl;

import com.muscat.trade.domain.entity.QScheduleLock;
import com.muscat.trade.domain.repository.ScheduleLockRepository;
import com.querydsl.jpa.impl.JPAQueryFactory;
import java.time.LocalDateTime;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;

/**
 * ScheduleLockRepository 구현체
 */
@Repository
@RequiredArgsConstructor
public class ScheduleLockRepositoryImpl implements ScheduleLockRepository {

  private static final QScheduleLock scheduleLock = QScheduleLock.scheduleLock;

  private final JPAQueryFactory queryFactory;

  @Override
  public boolean isHeld(String name, LocalDateTime nowUtc) {
    return queryFactory
      .selectOne()
      .from(scheduleLock)
      .where(scheduleLock.name.eq(name), scheduleLock.lockUntil.gt(nowUtc))
      .fetchFirst() != null;
  }
}
