package com.muscat.user.domain.account.repository;

import static org.assertj.core.api.Assertions.assertThat;

import com.muscat.jpatest.UserPostgresJpaTest;
import com.muscat.user.domain.account.entity.Account;
import com.muscat.user.domain.user.entity.User;
import java.util.List;
import java.util.stream.IntStream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;

@UserPostgresJpaTest
@DisplayName("계좌 목록 순서")
class AccountListOrderTest {

  @Autowired
  private AccountRepository accountRepository;

  @Autowired
  private TestEntityManager entityManager;

  @Test
  @DisplayName("앞 계좌의 행이 바뀐 뒤에도 만든 순서로 준다")
  void keepsCreationOrderAfterUpdate() {
    User owner = entityManager.persistAndFlush(
      User.builder().email("order@example.com").nickname("순서").keycloakId("kc-order").build());
    List<Long> created = IntStream.rangeClosed(1, 3)
      .mapToObj(i -> entityManager.persistAndFlush(Account.builder().user(owner)
        .accountNumber("1001-0000-900" + i).accountName("계좌" + (4 - i)).build()).getId())
      .toList();
    entityManager.getEntityManager()
      .createQuery("update Account a set a.accountName = '바뀐 이름' where a.id = :id")
      .setParameter("id", created.getFirst()).executeUpdate();
    entityManager.clear();

    assertThat(accountRepository.findByUserIdWithUser(owner.getId())).extracting(Account::getId)
      .containsExactlyElementsOf(created);
  }
}
