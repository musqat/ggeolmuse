package com.muscat.user.domain.user.service.impl;

import com.muscat.commonlib.util.Hashes;
import com.muscat.user.common.enums.response.UserResponse;
import com.muscat.user.common.exception.KeycloakException;
import com.muscat.user.common.exception.UserException;
import com.muscat.user.config.mail.MailService;
import com.muscat.user.domain.user.entity.EmailToken;
import com.muscat.user.domain.user.entity.PasswordResetToken;
import com.muscat.user.domain.user.entity.User;
import com.muscat.user.domain.user.repository.EmailTokenRepository;
import com.muscat.user.domain.user.repository.PasswordResetTokenRepository;
import com.muscat.user.domain.user.repository.UserRepository;
import com.muscat.user.domain.user.service.KeycloakService;
import com.muscat.user.domain.user.service.UserEmailService;
import com.muscat.user.domain.user.service.support.RateLimitService;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

// 이메일 인증 · 비밀번호 재설정 메일과 토큰(메일에는 원문, DB 에는 SHA-256, Keycloak 호출은 DB 트랜잭션 밖)
@Slf4j
@Service
@RequiredArgsConstructor
public class UserEmailServiceImpl implements UserEmailService {

  private final UserRepository userRepository;
  private final EmailTokenRepository emailTokenRepository;
  private final PasswordResetTokenRepository passwordResetTokenRepository;
  private final MailService mailService;
  private final KeycloakService keycloakService;
  private final PasswordEncoder passwordEncoder;
  private final RateLimitService rateLimitService;
  private final TransactionTemplate transactionTemplate;
  private final Clock clock;

  @Value("${app.mail.verification.expiry-hours:24}")
  private int expiryHours;

  @Value("${app.mail.password-reset.expiry-minutes:30}")
  private int passwordResetExpiryMinutes;

  @Override
  public User verifyEmail(String token) {
    EmailToken emailToken = emailTokenRepository.findByTokenWithUser(Hashes.sha256Hex(token))
      .orElseThrow(() -> {
        log.warn("유효하지 않은 이메일 인증 토큰");
        return new UserException(UserResponse.EMAIL_TOKEN_INVALID);
      });

    if (emailToken.isExpired(LocalDateTime.now(clock))) {
      log.warn("만료된 이메일 인증 토큰: userId={}", emailToken.getUser().getId());
      throw new UserException(UserResponse.EMAIL_TOKEN_EXPIRED);
    }

    User user = emailToken.getUser();
    markKeycloakEmailVerified(user);

    // 다시 읽은 사용자에 이메일 인증만 표시(Keycloak 호출 중 바뀐 활성 상태 등 유지)
    User verifiedUser = Objects.requireNonNull(transactionTemplate.execute(status -> {
      User current = findUserWithLock(user.getId());
      current.verifyEmail();
      emailTokenRepository.delete(emailToken);
      return userRepository.save(current);
    }));
    log.debug("이메일 인증 완료: {}", user.getEmail());

    return verifiedUser;
  }

  private void markKeycloakEmailVerified(User user) {
    try {
      keycloakService.markEmailVerified(user.getKeycloakId());
    } catch (KeycloakException e) {
      log.error("Keycloak 이메일 인증 표시 실패: keycloakId={}", user.getKeycloakId(), e);
      throw new UserException(UserResponse.EMAIL_VERIFY_FAILED);
    }
  }

  @Override
  @Transactional
  public void resendVerificationEmail(String email) {
    // Rate limiting 체크
    if (!rateLimitService.tryAcquire(RateLimitService.Mail.VERIFICATION, email)) {
      long remainingSeconds = rateLimitService.getRemainingWaitSeconds(RateLimitService.Mail.VERIFICATION, email);
      log.warn("인증 이메일 재발송 Rate limit 초과: email={}, 남은 대기 시간: {}초", email, remainingSeconds);
      throw new UserException(UserResponse.RATE_LIMIT_EXCEEDED);
    }

    // 가입 · 인증 여부 숨김(보낼 사람에게만 보내고 나머지도 같은 응답)
    Optional<User> user = userRepository.findByEmailIgnoreCase(email);
    if (user.isEmpty() || user.get().isEmailVerified()) {
      log.info("인증 메일 재발송 대상 아님(없는 사용자 또는 인증됨): {}", email);
      return;
    }

    issueVerificationToken(user.get());
    log.debug("이메일 재발송 완료: {}", email);
  }

  @Override
  @Transactional
  public void requestPasswordReset(String email) {
    // Rate limiting 체크
    if (!rateLimitService.tryAcquire(RateLimitService.Mail.PASSWORD_RESET, email)) {
      long remainingSeconds = rateLimitService.getRemainingWaitSeconds(RateLimitService.Mail.PASSWORD_RESET, email);
      log.warn("비밀번호 재설정 요청 Rate limit 초과: email={}, 남은 대기 시간: {}초", email, remainingSeconds);
      throw new UserException(UserResponse.RATE_LIMIT_EXCEEDED);
    }

    // 가입 여부 숨김(인증된 사용자에게만 보내고 나머지도 같은 응답)
    Optional<User> user = userRepository.findByEmailIgnoreCase(email);
    if (user.isEmpty() || !user.get().isEmailVerified()) {
      log.info("비밀번호 재설정 메일 대상 아님(없는 사용자 또는 미인증): {}", email);
      return;
    }

    createAndSendPasswordResetToken(user.get());
    log.info("비밀번호 재설정 이메일 발송 완료: {}", email);
  }

  @Override
  public void resetPassword(String token, String newPassword) {
    // 토큰을 잠가 사용함으로 먼저 저장(같은 링크로 동시에 오면 하나만 통과)
    PasswordResetToken resetToken = Objects.requireNonNull(transactionTemplate.execute(status -> {
      PasswordResetToken found = passwordResetTokenRepository.findByTokenWithUserForUpdate(Hashes.sha256Hex(token))
        .orElseThrow(() -> {
          log.warn("유효하지 않은 비밀번호 재설정 토큰");
          return new UserException(UserResponse.PASSWORD_RESET_TOKEN_INVALID);
        });
      if (!found.isValid(LocalDateTime.now(clock))) {
        log.warn("만료되었거나 이미 사용된 비밀번호 재설정 토큰: userId={}", found.getUser().getId());
        throw new UserException(UserResponse.PASSWORD_RESET_TOKEN_EXPIRED);
      }
      found.markAsUsed();
      passwordResetTokenRepository.save(found);
      return found;
    }));

    User user = resetToken.getUser();

    // Keycloak에서 비밀번호 변경
    try {
      keycloakService.resetPassword(user.getKeycloakId(), newPassword);
      log.info("Keycloak 비밀번호 재설정 성공: {}", user.getEmail());
    } catch (KeycloakException e) {
      log.error("Keycloak 비밀번호 재설정 실패: {}", user.getEmail(), e);
      transactionTemplate.executeWithoutResult(status -> {
        resetToken.reopen();
        passwordResetTokenRepository.save(resetToken);
      });
      throw new UserException(UserResponse.PASSWORD_RESET_FAILED);
    }

    // DB 해시를 바꾸고 재설정 링크를 다 지움(실패하면 링크를 다시 열어 같은 링크로 다시 시도)
    try {
      transactionTemplate.executeWithoutResult(status -> {
        User current = findUserWithLock(user.getId());
        current.changePassword(passwordEncoder.encode(newPassword));
        userRepository.save(current);
        passwordResetTokenRepository.deleteByUser(current);
      });
    } catch (RuntimeException e) {
      log.error("DB 비밀번호 저장 실패, 재설정 링크를 다시 엶: {}", user.getEmail(), e);
      transactionTemplate.executeWithoutResult(status -> {
        resetToken.reopen();
        passwordResetTokenRepository.save(resetToken);
      });
      throw new UserException(UserResponse.PASSWORD_RESET_FAILED);
    }
    logoutSessionsQuietly(user.getKeycloakId());

    log.info("비밀번호 재설정 완료: {}", user.getEmail());
  }

  @Override
  public User adminVerifyEmail(Long userId) {
    User user = findUser(userId);

    log.info("Admin이 사용자 이메일 강제 인증: userId={}, email={}",
      userId, user.getEmail());

    markKeycloakEmailVerified(user);

    User verifiedUser = Objects.requireNonNull(transactionTemplate.execute(status -> {
      User current = findUserWithLock(userId);
      current.verifyEmail();
      // 이메일 인증 토큰 삭제 (있다면)
      emailTokenRepository.deleteByUser(current);
      return userRepository.save(current);
    }));
    log.info("사용자 이메일 강제 인증 완료: {}", user.getEmail());

    return verifiedUser;
  }

  // 이메일 인증 토큰 생성 및 발송(메일에는 원문, DB 에는 SHA-256)
  @Override
  public void issueVerificationToken(User user) {
    emailTokenRepository.deleteByUser(user);

    String rawToken = UUID.randomUUID().toString();
    EmailToken token = EmailToken.issue(user, Hashes.sha256Hex(rawToken), LocalDateTime.now(clock).plusHours(expiryHours));

    emailTokenRepository.save(token);

    mailService.sendVerificationEmail(user.getEmail(), rawToken);
  }

  // 비밀번호 재설정 토큰 생성 및 발송(메일에는 원문, DB 에는 SHA-256)
  private void createAndSendPasswordResetToken(User user) {
    String rawToken = UUID.randomUUID().toString();
    PasswordResetToken token = PasswordResetToken.issue(user, Hashes.sha256Hex(rawToken),
      LocalDateTime.now(clock).plusMinutes(passwordResetExpiryMinutes));

    passwordResetTokenRepository.save(token);

    mailService.sendPasswordResetEmail(user.getEmail(), rawToken);
  }

  // 비밀번호가 바뀐 사용자의 Keycloak 세션 종료(실패하면 로그만, 비밀번호는 이미 바뀜)
  private void logoutSessionsQuietly(String keycloakId) {
    try {
      keycloakService.logoutUserSessions(keycloakId);
    } catch (KeycloakException e) {
      log.error("비밀번호 변경 뒤 세션 종료 실패: keycloakId={}", keycloakId, e);
    }
  }

  // 미인증 정리와 겹치지 않게 행을 잠근 사용자
  private User findUserWithLock(Long userId) {
    return userRepository.findByIdWithLock(userId)
      .orElseThrow(() -> new UserException(UserResponse.USER_NOT_FOUND));
  }

  private User findUser(Long userId) {
    return userRepository.findById(userId)
      .orElseThrow(() -> {
        log.warn("사용자 조회 실패 - ID 없음: {}", userId);
        return new UserException(UserResponse.USER_NOT_FOUND);
      });
  }
}
