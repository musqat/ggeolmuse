package com.muscat.user.domain.account.repository;

import static org.assertj.core.api.Assertions.assertThat;

import com.muscat.jpatest.UserPostgresJpaTest;
import com.muscat.user.domain.account.entity.Account;
import com.muscat.user.domain.account.entity.AccountDeletion;
import com.muscat.user.domain.user.entity.User;
import java.time.LocalDateTime;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;

@UserPostgresJpaTest
@DisplayName("계좌 삭제 기록 레포지토리")
class AccountDeletionRepositoryTest {

  private static final LocalDateTime T = LocalDateTime.of(2026, 12, 20, 9, 0);

  @Autowired
  private AccountDeletionRepository accountDeletionRepository;

  @Autowired
  private TestEntityManager entityManager;

  private void save(long accountId, LocalDateTime publishedAt) {
    User owner = User.builder().id(7L).email("owner@example.com").nickname("주인").keycloakId("kc-owner").build();
    Account account = Account.builder().id(accountId).user(owner).accountNumber("1001-0000-" + accountId).accountName("연습").build();
    AccountDeletion deletion = AccountDeletion.of(account, "사용자 요청", T);
    if (publishedAt != null) {
      deletion.markEventPublished(publishedAt);
    }
    accountDeletionRepository.saveAndFlush(deletion);
  }

  @Test
  @DisplayName("이벤트를 못 보낸 기록만 찾고 계좌 · 사용자 · 이유를 그대로 되읽는다")
  void findPending() {
    save(1L, null);
    save(2L, T);
    entityManager.clear();

    assertThat(accountDeletionRepository.findByEventPublishedAtIsNull())
      .singleElement()
      .satisfies(pending -> {
        assertThat(pending.getAccountId()).isEqualTo(1L);
        assertThat(pending.getUserId()).isEqualTo(7L);
        assertThat(pending.getAccountName()).isEqualTo("연습");
        assertThat(pending.getDeletionReason()).isEqualTo("사용자 요청");
      });
  }

  @Test
  @DisplayName("보낸 지 기준 시각이 지난 기록만 지운다")
  void deletePublishedBefore() {
    save(1L, T.minusDays(2));
    save(2L, T);
    save(3L, null);
    entityManager.clear();

    long deleted = accountDeletionRepository.deleteByEventPublishedAtBefore(T.minusDays(1));

    assertThat(deleted).isEqualTo(1);
    assertThat(accountDeletionRepository.existsById(1L)).isFalse();
    assertThat(accountDeletionRepository.existsById(2L)).isTrue();
    assertThat(accountDeletionRepository.existsById(3L)).isTrue();
  }
}
