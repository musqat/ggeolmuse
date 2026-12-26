package com.muscat.user.domain.user.service.support;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

import com.muscat.user.domain.account.entity.Account;
import com.muscat.user.domain.account.entity.AccountDeletion;
import com.muscat.user.domain.account.repository.AccountDeletionRepository;
import com.muscat.user.domain.user.entity.User;
import com.muscat.user.domain.user.entity.UserDeletion;
import com.muscat.user.domain.user.repository.UserDeletionRepository;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("오래 끝나지 않은 탈퇴 · 계좌 삭제 지표")
class OverdueDeletionReporterTest {

  private static final ZoneId ZONE = ZoneId.of("Asia/Seoul");
  private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 26, 9, 0);

  private final UserDeletionRepository users = mock(UserDeletionRepository.class);
  private final AccountDeletionRepository accounts = mock(AccountDeletionRepository.class);
  private final SimpleMeterRegistry registry = new SimpleMeterRegistry();
  private final OverdueDeletionReporter reporter = new OverdueDeletionReporter(users, accounts, registry,
    Clock.fixed(NOW.atZone(ZONE).toInstant(), ZONE));

  private double overdue(String target) {
    return registry.get("user.deletions.overdue").tag("target", target).gauge().value();
  }

  private static AccountDeletion accountDeletion(LocalDateTime deletedAt) {
    return AccountDeletion.of(Account.builder().id(3L).user(User.builder().id(7L).build()).build(), "사용자 요청", deletedAt);
  }

  @Test
  @DisplayName("한 번도 세지 않았어도 0 으로 나온다")
  void beforeFirstReport_Zero() {
    assertThat(overdue("user")).isZero();
    assertThat(overdue("account")).isZero();
  }

  @Test
  @DisplayName("한 시간 넘게 남은 기록만 세고, 끝나면 0 으로 돌린다")
  void countsOnlyOverdue() {
    given(users.findByEventPublishedAtIsNullOrKeycloakDeletedAtIsNull()).willReturn(List.of(
      UserDeletion.of("kc-1", NOW.minusHours(3)),
      UserDeletion.of("kc-2", NOW.minusMinutes(61)),
      UserDeletion.of("kc-3", NOW.minusMinutes(59))), List.of());
    given(accounts.findByEventPublishedAtIsNull()).willReturn(List.of(
      accountDeletion(NOW.minusHours(2)), accountDeletion(NOW)), List.of());

    reporter.report();
    assertThat(overdue("user")).isEqualTo(2.0);
    assertThat(overdue("account")).isEqualTo(1.0);

    reporter.report();
    assertThat(overdue("user")).isZero();
    assertThat(overdue("account")).isZero();
  }
}
