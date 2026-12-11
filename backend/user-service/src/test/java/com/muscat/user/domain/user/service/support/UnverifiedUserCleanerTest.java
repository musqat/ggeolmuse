package com.muscat.user.domain.user.service.support;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import com.muscat.user.domain.user.entity.User;
import com.muscat.user.domain.user.repository.PasswordResetTokenRepository;
import com.muscat.user.domain.user.repository.UserRepository;
import com.muscat.user.domain.user.service.UserService;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

@DisplayName("기한이 지난 미인증 계정 정리")
class UnverifiedUserCleanerTest {

  private static final ZoneId ZONE = ZoneId.of("Asia/Seoul");
  private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 12, 9, 0);

  private final UserRepository userRepository = mock(UserRepository.class);
  private final PasswordResetTokenRepository resetTokens = mock(PasswordResetTokenRepository.class);
  private final UserService userService = mock(UserService.class);
  private final UnverifiedUserCleaner cleaner = new UnverifiedUserCleaner(userRepository, resetTokens, userService,
    Clock.fixed(NOW.atZone(ZONE).toInstant(), ZONE));

  private static User user(long id) {
    User user = User.builder().email(id + "@b.com").build();
    ReflectionTestUtils.setField(user, "id", id);
    return user;
  }

  @Test
  @DisplayName("가입한 지 7일 넘은 미인증 계정을 지우고 기한이 지난 재설정 링크를 지운다")
  void cleanUp_DeletesOldUnverifiedAndExpiredResetTokens() {
    given(userRepository.findTop100ByEmailVerifiedFalseAndCreatedAtBeforeOrderByIdAsc(NOW.minusDays(7)))
      .willReturn(List.of(user(1L), user(2L)));

    cleaner.cleanUp();

    verify(userService).deleteUnverified(1L);
    verify(userService).deleteUnverified(2L);
    verify(resetTokens).deleteByExpiryDateBefore(NOW);
  }

  @Test
  @DisplayName("한 명을 못 지워도 나머지는 지운다")
  void cleanUp_ContinuesAfterFailure() {
    given(userRepository.findTop100ByEmailVerifiedFalseAndCreatedAtBeforeOrderByIdAsc(any()))
      .willReturn(List.of(user(1L), user(2L)));
    willThrow(new IllegalStateException("db")).given(userService).deleteUnverified(1L);

    cleaner.cleanUp();

    verify(userService).deleteUnverified(2L);
  }
}
