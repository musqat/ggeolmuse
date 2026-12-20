package com.muscat.user.domain.account.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import java.time.LocalDateTime;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.springframework.data.domain.Persistable;

// 지운 계좌 하나의 삭제 이벤트 기록(계좌 행은 지워져 이벤트에 실을 값을 여기 둠)
@Entity
@Table(name = "account_deletions")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class AccountDeletion implements Persistable<Long> {

  @Id
  private Long accountId;

  @Column(nullable = false)
  private Long userId;

  @Column(nullable = false, length = 20)
  private String accountNumber;

  @Column(nullable = false, length = 50)
  private String accountName;

  @Column(nullable = false)
  private String deletionReason;

  @Column(nullable = false)
  private LocalDateTime deletedAt;

  private LocalDateTime eventPublishedAt;

  // save 가 merge 대신 persist 로 INSERT
  @Transient
  private boolean newEntity = true;

  public static AccountDeletion of(Account account, String deletionReason, LocalDateTime deletedAt) {
    AccountDeletion deletion = new AccountDeletion();
    deletion.accountId = account.getId();
    deletion.userId = account.getUser().getId();
    deletion.accountNumber = account.getAccountNumber();
    deletion.accountName = account.getAccountName();
    deletion.deletionReason = deletionReason;
    deletion.deletedAt = deletedAt;
    return deletion;
  }

  public void markEventPublished(LocalDateTime at) {
    this.eventPublishedAt = at;
  }

  @Override
  public Long getId() {
    return accountId;
  }

  @Override
  public boolean isNew() {
    return newEntity;
  }

  @PostLoad
  @PostPersist
  void markPersisted() {
    this.newEntity = false;
  }
}
