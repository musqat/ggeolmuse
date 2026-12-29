package com.muscat.user.domain.account.repository.impl;

import com.muscat.user.domain.account.entity.Account;
import com.muscat.user.domain.account.entity.QAccount;
import com.muscat.user.domain.account.entity.QAccountHistory;
import com.muscat.user.domain.account.repository.AccountRepositoryCustom;
import com.muscat.user.domain.user.entity.QUser;
import com.querydsl.core.types.Projections;
import com.querydsl.core.types.dsl.NumberExpression;
import com.querydsl.jpa.impl.JPAQueryFactory;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import jakarta.persistence.PersistenceContext;
import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;

/**
 * AccountRepositoryCustom 구현체
 */
@Repository
@RequiredArgsConstructor
public class AccountRepositoryCustomImpl implements AccountRepositoryCustom {

  private final JPAQueryFactory queryFactory;
  @PersistenceContext
  private EntityManager entityManager;
  private static final QAccount account = QAccount.account;
  private static final QUser user = QUser.user;
  private static final QAccountHistory history = QAccountHistory.accountHistory;

  @Override
  public List<Account> findByUserIdWithUser(Long userId) {
    return queryFactory
      .selectFrom(account)
      .join(account.user, user).fetchJoin()
      .where(account.user.id.eq(userId))
      .orderBy(account.id.asc())
      .fetch();
  }

  @Override
  public Optional<Account> findByIdAndUserId(Long accountId, Long userId) {
    Account result = queryFactory
      .selectFrom(account)
      .join(account.user, user).fetchJoin()
      .where(
        account.id.eq(accountId),
        account.user.id.eq(userId)
      )
      .fetchOne();
    return Optional.ofNullable(result);
  }

  @Override
  public boolean existsByUserIdAndAccountName(Long userId, String accountName) {
    Integer result = queryFactory
      .selectOne()
      .from(account)
      .where(
        account.user.id.eq(userId),
        account.accountName.eq(accountName)
      )
      .fetchFirst();
    return result != null;
  }

  @Override
  public Optional<Account> findByIdAndUserIdWithLock(Long accountId, Long userId) {
    Account result = queryFactory
      .selectFrom(account)
      .join(account.user, user).fetchJoin()  // N+1 방지
      .where(
        account.id.eq(accountId),
        account.user.id.eq(userId)
      )
      .setLockMode(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
      .fetchOne();
    return Optional.ofNullable(result);
  }

  @Override
  public Optional<Account> findByIdWithLock(Long accountId) {
    Account result = queryFactory
      .selectFrom(account)
      .join(account.user, user).fetchJoin()  // N+1 방지
      .where(account.id.eq(accountId))
      .setLockMode(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
      .fetchOne();
    return Optional.ofNullable(result);
  }

  @Override
  public List<Account> findByUserIdWithLock(Long userId) {
    // id 만 읽는 행 잠금(컨텍스트의 낡은 계좌와 버전을 견주지 않음) 뒤 계좌를 DB 값으로 채움
    List<Long> ids = queryFactory
      .select(account.id)
      .from(account)
      .where(account.user.id.eq(userId))
      .orderBy(account.id.asc())
      .setLockMode(LockModeType.PESSIMISTIC_WRITE)
      .fetch();
    return ids.stream().map(id -> {
      Account locked = entityManager.find(Account.class, id);
      entityManager.refresh(locked);
      return locked;
    }).toList();
  }

  @Override
  public List<LedgerGap> findLedgerGaps() {
    NumberExpression<BigDecimal> gapKrw = account.balanceKrw
      .subtract(account.ledgerOpeningKrw)
      .subtract(history.deltaKrw.sumBigDecimal().coalesce(BigDecimal.ZERO));
    NumberExpression<BigDecimal> gapUsd = account.balanceUsd
      .subtract(account.ledgerOpeningUsd)
      .subtract(history.deltaUsd.sumBigDecimal().coalesce(BigDecimal.ZERO));
    return queryFactory
      .select(Projections.constructor(LedgerGap.class, account.id, gapKrw, gapUsd))
      .from(account)
      .leftJoin(history).on(history.account.eq(account))
      .groupBy(account.id, account.balanceKrw, account.balanceUsd, account.ledgerOpeningKrw, account.ledgerOpeningUsd)
      .having(gapKrw.ne(BigDecimal.ZERO).or(gapUsd.ne(BigDecimal.ZERO)))
      .orderBy(account.id.asc())
      .fetch();
  }

}
