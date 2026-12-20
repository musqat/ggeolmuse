package com.muscat.user.domain.account.service.support;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import com.muscat.user.common.enums.response.UserResponse;
import com.muscat.user.common.exception.UserException;
import com.muscat.user.domain.account.entity.Account;
import com.muscat.user.domain.account.entity.AccountDeletion;
import com.muscat.user.domain.account.port.AccountEventPort;
import com.muscat.user.domain.account.repository.AccountDeletionRepository;
import com.muscat.user.domain.user.entity.User;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("계좌 삭제 이벤트 보내기 · 다시 보내기")
class AccountDeletionPublisherTest {

  private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 20, 9, 0);

  private final AccountDeletionRepository repository = mock(AccountDeletionRepository.class);
  private final AccountEventPort port = mock(AccountEventPort.class);
  private final Clock clock = Clock.fixed(NOW.toInstant(ZoneOffset.ofHours(9)), ZoneId.of("Asia/Seoul"));
  private final AccountDeletionPublisher publisher = new AccountDeletionPublisher(repository, port, clock);

  private static AccountDeletion deletion(long accountId) {
    User owner = User.builder().id(7L).email("owner@example.com").nickname("주인").keycloakId("kc-owner").build();
    Account account = Account.builder().id(accountId).user(owner).accountNumber("1001-0000-" + accountId).accountName("연습").build();
    return AccountDeletion.of(account, "사용자 요청", NOW.minusMinutes(1));
  }

  @Test
  @DisplayName("기록을 보내면 보낸 시각을 남긴다")
  void publish_Sent_MarksPublished() {
    AccountDeletion pending = deletion(3L);
    given(repository.findById(3L)).willReturn(Optional.of(pending));

    publisher.publish(3L);

    verify(port).publishAccountDeleted(pending);
    assertThat(pending.getEventPublishedAt()).isEqualTo(NOW);
    verify(repository).save(pending);
  }

  @Test
  @DisplayName("못 보내면 기록을 남긴 채 예외를 내지 않는다(다시 보내기가 맡음)")
  void publish_SendFails_KeepsPending() {
    AccountDeletion pending = deletion(3L);
    given(repository.findById(3L)).willReturn(Optional.of(pending));
    willThrow(new UserException(UserResponse.EVENT_PUBLISH_FAILED)).given(port).publishAccountDeleted(pending);

    assertThatCode(() -> publisher.publish(3L)).doesNotThrowAnyException();

    assertThat(pending.getEventPublishedAt()).isNull();
    verify(repository, never()).save(any());
  }

  @Test
  @DisplayName("이미 보낸 기록은 다시 보내지 않는다")
  void publish_AlreadyPublished_Skips() {
    AccountDeletion done = deletion(3L);
    done.markEventPublished(NOW.minusMinutes(1));
    given(repository.findById(3L)).willReturn(Optional.of(done));

    publisher.publish(3L);

    verify(port, never()).publishAccountDeleted(any(AccountDeletion.class));
  }

  @Test
  @DisplayName("다시 보내기는 못 보낸 기록을 모두 보내고 보낸 지 하루 지난 기록을 지운다")
  void retryPending_SendsAllAndPurges() {
    AccountDeletion first = deletion(3L);
    AccountDeletion second = deletion(4L);
    given(repository.findByEventPublishedAtIsNull()).willReturn(List.of(first, second));

    publisher.retryPending();

    verify(port).publishAccountDeleted(first);
    verify(port).publishAccountDeleted(second);
    verify(repository).deleteByEventPublishedAtBefore(NOW.minusDays(1));
  }
}
