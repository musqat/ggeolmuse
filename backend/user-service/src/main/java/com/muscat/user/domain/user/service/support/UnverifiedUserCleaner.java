package com.muscat.user.domain.user.service.support;

import com.muscat.user.domain.user.entity.User;
import com.muscat.user.domain.user.repository.PasswordResetTokenRepository;
import com.muscat.user.domain.user.repository.UserRepository;
import com.muscat.user.domain.user.service.UserService;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

// 오래 인증하지 않은 계정과 기한이 지난 재설정 링크를 지우는 컴포넌트
@Slf4j
@Component
@RequiredArgsConstructor
public class UnverifiedUserCleaner {

  // 미인증 계정을 지우기 전까지 두는 기간
  static final Duration KEEP_UNVERIFIED = Duration.ofDays(7);

  private final UserRepository userRepository;
  private final PasswordResetTokenRepository passwordResetTokenRepository;
  private final UserService userService;
  private final Clock clock;

  // 6시간마다(파드 하나만)
  @Scheduled(fixedDelayString = "PT6H", initialDelayString = "PT15M")
  @SchedulerLock(name = "unverified-user-cleanup", lockAtMostFor = "30m", lockAtLeastFor = "1m")
  public void cleanUp() {
    LocalDateTime now = LocalDateTime.now(clock);
    int deleted = 0;
    for (User user : userRepository.findTop100ByEmailVerifiedFalseAndCreatedAtBeforeOrderByIdAsc(
      now.minus(KEEP_UNVERIFIED))) {
      try {
        if (userService.deleteUnverified(user.getId())) {
          deleted++;
        }
      } catch (RuntimeException e) {
        log.warn("미인증 사용자 정리 실패 - 다음 정리에서 다시: userId={}, error={}", user.getId(), e.getMessage());
      }
    }
    long tokens = passwordResetTokenRepository.deleteByExpiryDateBefore(now);
    if (deleted > 0 || tokens > 0) {
      log.info("미인증 사용자 {}명 · 기한이 지난 재설정 링크 {}건 지움", deleted, tokens);
    }
  }
}
