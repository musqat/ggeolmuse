package com.muscat.user.domain.user.service.impl;

import com.muscat.user.common.enums.response.KeycloakResponse;
import com.muscat.user.common.enums.response.UserResponse;
import com.muscat.user.common.exception.KeycloakException;
import com.muscat.user.common.exception.UniqueViolations;
import com.muscat.user.common.exception.UserException;
import com.muscat.user.common.validation.NicknameRule;
import com.muscat.user.domain.account.entity.Account;
import com.muscat.user.domain.account.repository.AccountRepository;
import com.muscat.user.domain.account.service.AccountService;
import com.muscat.user.domain.user.dto.request.UpdateProfileRequestDto;
import com.muscat.user.domain.user.entity.User;
import com.muscat.user.domain.user.repository.EmailTokenRepository;
import com.muscat.user.domain.user.repository.PasswordResetTokenRepository;
import com.muscat.user.domain.user.repository.UserRepository;
import com.muscat.user.domain.user.service.KeycloakService;
import com.muscat.user.domain.user.service.UserEmailService;
import com.muscat.user.domain.user.service.UserService;
import com.muscat.user.domain.user.service.support.RevokedSubjects;
import com.muscat.user.domain.user.service.support.UserDeletionCleaner;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

// 가입 · 프로필 · 비밀번호 변경 · 탈퇴(Keycloak 호출은 DB 트랜잭션 밖, 트랜잭션은 DB 를 쓰는 곳에만)
@Slf4j
@Service
@RequiredArgsConstructor
public class UserServiceImpl implements UserService {

  private final UserRepository userRepository;
  private final EmailTokenRepository emailTokenRepository;
  private final PasswordResetTokenRepository passwordResetTokenRepository;
  private final AccountRepository accountRepository;
  private final KeycloakService keycloakService;
  private final RevokedSubjects revokedSubjects;
  private final PasswordEncoder passwordEncoder;
  private final TransactionTemplate transactionTemplate;
  private final UserDeletionCleaner userDeletionCleaner;
  private final UserEmailService userEmailService;
  private final AccountService accountService;
  private final Clock clock;

  // 비밀번호 없는 사용자(구글)의 탈퇴 허용 로그인 시간(훔친 access token 만으로는 탈퇴 불가)
  private static final Duration REAUTH_WINDOW = Duration.ofMinutes(5);

  // 닉네임 유일 제약 이름
  private static final String NICKNAME_UNIQUE = "uk_users_nickname";

  @Override
  public User registerUser(String rawEmail, String password, String nickname) {
    // 대소문자 · 앞뒤 공백만 다른 이메일은 같은 사용자
    String email = rawEmail.strip().toLowerCase(Locale.ROOT);
    if (userRepository.existsByEmailIgnoreCase(email)) {
      log.warn("회원가입 실패 - 이미 존재하는 이메일: {}", email);
      throw new UserException(UserResponse.EMAIL_ALREADY_EXISTS);
    }
    if (userRepository.existsByNickname(nickname)) {
      log.warn("회원가입 실패 - 이미 쓰는 닉네임: {}", nickname);
      throw new UserException(UserResponse.NICKNAME_ALREADY_EXISTS);
    }

    String keycloakId = createKeycloakUser(email, password);
    log.info("Keycloak 사용자 생성 성공: {}", email);

    try {
      User savedUser = Objects.requireNonNull(transactionTemplate.execute(status -> {
        User user = User.createLocal(email, nickname, keycloakId);
        user.changePassword(passwordEncoder.encode(password));
        User saved = userRepository.save(user);
        userEmailService.issueVerificationToken(saved);
        accountService.createDefaultAccount(saved);
        return saved;
      }));

      log.info("회원가입 성공: {}", email);
      return savedUser;

    } catch (RuntimeException e) {
      log.error("DB 저장 중 오류: {}", e.getMessage(), e);
      deleteKeycloakUserQuietly(keycloakId);
      if (e instanceof DataIntegrityViolationException violation && UniqueViolations.of(violation, NICKNAME_UNIQUE)) {
        throw new UserException(UserResponse.NICKNAME_ALREADY_EXISTS);
      }
      throw new UserException(UserResponse.INTERNAL_SERVER_ERROR);
    }
  }

  // Keycloak 계정 만들기(가입이 끊겨 Keycloak 에만 남은 계정이 있으면 지우고 다시)
  private String createKeycloakUser(String email, String password) {
    try {
      return keycloakService.createUser(email, password);
    } catch (KeycloakException e) {
      if (!KeycloakResponse.USER_ALREADY_EXISTS.name().equals(e.getErrorCode())) {
        throw e;
      }
    }
    String abandonedId = keycloakService.findAbandonedUserId(email);
    // 그 밖에 Keycloak 에만 있는 계정은 이미 가입된 이메일로 거절(구글 가입 등, 이메일 확인 없이 연결하면 남의 이메일로 인증된 계정을 얻음)
    if (abandonedId == null || userRepository.findByKeycloakId(abandonedId).isPresent()) {
      log.warn("회원가입 실패 - Keycloak 에 이미 있는 이메일: {}", email);
      throw new UserException(UserResponse.EMAIL_ALREADY_EXISTS);
    }
    keycloakService.deleteUser(abandonedId);
    log.info("가입이 끊겨 남은 Keycloak 사용자를 지움: {}", email);
    return keycloakService.createUser(email, password);
  }

  // 구글 이름을 닉네임 규칙에 맞게 다듬은 값(규칙에 못 맞추거나 다른 사용자가 쓰면 null)
  private String availableNickname(String name) {
    String cleaned = NicknameRule.clean(name);
    if (cleaned == null || userRepository.existsByNickname(cleaned)) {
      log.info("구글 이름을 닉네임으로 못 씀 - 비워 두고 만듦");
      return null;
    }
    return cleaned;
  }

  // Keycloak 계정 삭제(실패하면 로그만)
  private void deleteKeycloakUserQuietly(String keycloakId) {
    try {
      keycloakService.deleteUser(keycloakId);
      log.info("Keycloak 사용자 삭제 완료: {}", keycloakId);
    } catch (KeycloakException e) {
      log.error("Keycloak 사용자 삭제 실패 - Keycloak 계정이 남음: keycloakId={}", keycloakId, e);
    }
  }

  @Override
  @Transactional
  public User createUserFromKeycloak(String keycloakId, String email, String nickname, boolean emailVerified) {
    // 이미 DB 에 있는지 확인
    if (userRepository.existsByEmailIgnoreCase(email)) {
      log.warn("Keycloak 동기화 실패 - 이미 존재하는 이메일: {}", email);
      throw new UserException(UserResponse.EMAIL_ALREADY_EXISTS);
    }

    User user = User.createLocal(email, availableNickname(nickname), keycloakId);
    // email_verified 클레임이 참일 때만 인증 상태(비밀번호는 비워 둠)
    if (emailVerified) {
      user.verifyEmail();
    }
    user.recordLogin(LocalDateTime.now(clock));

    User savedUser = userRepository.save(user);
    accountService.createDefaultAccount(savedUser);
    log.info("Keycloak OAuth 사용자 동기화 완료: {}", email);
    return savedUser;
  }

  @Override
  public User getOrCreateProfile(String keycloakId, String email, String nickname, boolean emailVerified) {
    try {
      User user = Objects.requireNonNull(transactionTemplate.execute(status ->
        loadOrCreateProfile(keycloakId, email, nickname, emailVerified)));
      return emailVerified && !user.isEmailVerified() ? verifyLinkedUser(user) : user;
    } catch (DataIntegrityViolationException | UserException e) {
      // 같은 사용자의 다른 요청이 먼저 만들었으면 그 프로필
      return userRepository.findByKeycloakId(keycloakId).orElseThrow(() -> e);
    }
  }

  // 인증 전 가입자가 같은 이메일의 구글로 로그인하면 인증 표시(가입 때 비밀번호와 열린 세션은 남이 만든 것일 수 있어 지움)
  private User verifyLinkedUser(User user) {
    try {
      keycloakService.removePassword(user.getKeycloakId());
      keycloakService.logoutUserSessions(user.getKeycloakId());
    } catch (KeycloakException e) {
      log.error("구글로 이은 사용자의 가입 비밀번호를 못 지워 미인증으로 둠: userId={}", user.getId(), e);
      return user;
    }
    User verified = Objects.requireNonNull(transactionTemplate.execute(status -> {
      User current = userRepository.findByIdWithLock(user.getId())
        .orElseThrow(() -> new UserException(UserResponse.USER_NOT_FOUND));
      current.verifyEmail();
      current.changePassword(null);
      return userRepository.save(current);
    }));
    log.info("구글로 이은 사용자의 이메일 인증 완료: userId={}", user.getId());
    return verified;
  }

  private User loadOrCreateProfile(String keycloakId, String email, String nickname, boolean emailVerified) {
    Optional<User> found = userRepository.findByKeycloakId(keycloakId);
    if (found.isEmpty()) {
      if (email == null || email.isBlank()) {
        throw new UserException(UserResponse.USER_NOT_FOUND);
      }
      // 탈퇴한 사용자의 남은 토큰으로는 다시 만들지 않음
      if (userDeletionCleaner.wasDeleted(keycloakId)) {
        log.warn("탈퇴한 사용자의 토큰으로 프로필 요청 - 만들지 않음: keycloakId={}", keycloakId);
        throw new UserException(UserResponse.USER_NOT_FOUND);
      }
      return createUserFromKeycloak(keycloakId, email, nickname, emailVerified);
    }

    User user = found.get();
    if (email != null && !email.isBlank() && !email.equalsIgnoreCase(user.getEmail())) {
      // 그 email 을 다른 사용자가 쓰면 바꾸지 않음
      if (userRepository.existsByEmailIgnoreCase(email)) {
        log.warn("email 을 맞추지 못함 - 다른 사용자가 사용 중: keycloakId={}", keycloakId);
      } else {
        user.changeEmail(email);
        userRepository.save(user);
      }
    }
    return user;
  }

  @Override
  public void deleteAccount(String keycloakId, String password, Instant authTime) {
    transactionTemplate.executeWithoutResult(status -> {
      User user = userRepository.findByKeycloakIdWithAccounts(keycloakId)
        .orElseThrow(() -> new UserException(UserResponse.USER_NOT_FOUND));

      if (user.getPasswordHash() != null) {
        if (password == null || !passwordEncoder.matches(password, user.getPasswordHash())) {
          log.warn("계정 삭제 실패 - 비밀번호 불일치: keycloakId={}", keycloakId);
          throw new UserException(UserResponse.INVALID_PASSWORD);
        }
      } else if (authTime == null || authTime.isBefore(clock.instant().minus(REAUTH_WINDOW))) {
        log.warn("계정 삭제 실패 - 다시 로그인 필요: keycloakId={}", keycloakId);
        throw new UserException(UserResponse.REAUTH_REQUIRED);
      }

      removeLocalUser(user);
    });
    revokedSubjects.revoke(keycloakId);
    userDeletionCleaner.cleanUp(keycloakId);

    log.info("계정 삭제 완료: keycloakId={}", keycloakId);
  }

  @Override
  public void changePassword(String keycloakId, String currentPassword, String newPassword) {
    User user = userRepository.findByKeycloakId(keycloakId)
      .orElseThrow(() -> new UserException(UserResponse.USER_NOT_FOUND));

    // 해시가 없는 소셜 사용자도 같은 400(401 은 프론트가 세션 만료로 처리)
    if (user.getPasswordHash() == null
      || !passwordEncoder.matches(currentPassword, user.getPasswordHash())) {
      log.warn("비밀번호 변경 실패 - 현재 비밀번호 불일치: keycloakId={}", keycloakId);
      throw new UserException(UserResponse.INVALID_PASSWORD);
    }

    // Keycloak 과 DB 해시를 같이 변경(탈퇴 · 비밀번호 변경 확인이 DB 해시를 봄)
    try {
      keycloakService.resetPassword(user.getKeycloakId(), newPassword);
    } catch (KeycloakException e) {
      log.error("Keycloak 비밀번호 변경 실패: keycloakId={}", keycloakId, e);
      throw new UserException(UserResponse.PASSWORD_CHANGE_FAILED);
    }

    // DB 해시 저장 실패 시 Keycloak 비밀번호 원복
    try {
      savePasswordHash(user.getId(), passwordEncoder.encode(newPassword));
    } catch (RuntimeException e) {
      log.error("DB 비밀번호 저장 실패, Keycloak 을 되돌림: keycloakId={}", keycloakId, e);
      revertKeycloakPasswordQuietly(user.getKeycloakId(), currentPassword);
      throw new UserException(UserResponse.PASSWORD_CHANGE_FAILED);
    }
    logoutSessionsQuietly(user.getKeycloakId());
  }

  // 잠가 다시 읽은 사용자에 비밀번호 해시만 저장(Keycloak 호출 중 바뀐 다른 칸 유지)
  private void savePasswordHash(Long userId, String passwordHash) {
    transactionTemplate.executeWithoutResult(status -> {
      User current = userRepository.findByIdWithLock(userId)
        .orElseThrow(() -> new UserException(UserResponse.USER_NOT_FOUND));
      current.changePassword(passwordHash);
      userRepository.save(current);
    });
  }

  private void revertKeycloakPasswordQuietly(String keycloakId, String password) {
    try {
      keycloakService.resetPassword(keycloakId, password);
    } catch (KeycloakException e) {
      log.error("Keycloak 비밀번호 되돌리기 실패, 손으로 맞춰야 함: keycloakId={}", keycloakId, e);
    }
  }

  @Override
  @Transactional
  public User updateProfile(String keycloakId, UpdateProfileRequestDto request) {
    User user = userRepository.findByKeycloakId(keycloakId)
      .orElseThrow(() -> {
        log.warn("프로필 수정 실패 - 사용자 없음: keycloakId={}", keycloakId);
        return new UserException(UserResponse.USER_NOT_FOUND);
      });

    if (request.getNickname() != null) {
      changeNickname(user, request.getNickname());
    }
    log.debug("프로필 수정 완료: keycloakId={}", keycloakId);

    return user;
  }

  @Override
  @Transactional
  public User adminUpdateNickname(Long userId, String nickname) {
    User user = findUser(userId);

    log.info("Admin이 사용자 닉네임 강제 변경: userId={}, oldNickname={}, newNickname={}",
      userId, user.getNickname(), nickname);

    changeNickname(user, nickname);
    return user;
  }

  // 다른 사용자가 쓰는 닉네임이면 거절
  private void changeNickname(User user, String nickname) {
    if (!nickname.equals(user.getNickname()) && userRepository.existsByNickname(nickname)) {
      log.warn("닉네임 변경 실패 - 닉네임 중복: {}", nickname);
      throw new UserException(UserResponse.NICKNAME_ALREADY_EXISTS);
    }
    user.changeNickname(nickname);
    userRepository.save(user);
    // 확인과 저장 사이에 같은 닉네임이 먼저 들어오면 유일 제약이 막음
    try {
      userRepository.flush();
    } catch (DataIntegrityViolationException e) {
      if (UniqueViolations.of(e, NICKNAME_UNIQUE)) {
        throw new UserException(UserResponse.NICKNAME_ALREADY_EXISTS);
      }
      throw e;
    }
  }

  @Override
  public void adminUpdatePassword(Long userId, String newPassword) {
    User user = findUser(userId);

    log.info("Admin이 사용자 비밀번호 강제 변경: userId={}, email={}",
      userId, user.getEmail());

    // DB 해시 저장 뒤 Keycloak 변경(Keycloak 실패 시 옛 해시로 원복)
    String previousHash = user.getPasswordHash();
    savePasswordHash(userId, passwordEncoder.encode(newPassword));

    try {
      keycloakService.resetPassword(user.getKeycloakId(), newPassword);
      log.info("Keycloak 비밀번호 재설정 성공: {}", user.getEmail());
    } catch (RuntimeException e) {
      log.error("Keycloak 비밀번호 재설정 실패, DB 해시를 되돌림: {}", user.getEmail(), e);
      restorePasswordHashQuietly(user, previousHash);
      throw new UserException(UserResponse.INTERNAL_SERVER_ERROR);
    }
    logoutSessionsQuietly(user.getKeycloakId());

    log.info("사용자 비밀번호 강제 변경 완료: {}", user.getEmail());
  }

  // DB 비밀번호 해시 원복(실패하면 로그만)
  private void restorePasswordHashQuietly(User user, String passwordHash) {
    try {
      savePasswordHash(user.getId(), passwordHash);
    } catch (RuntimeException e) {
      log.error("DB 비밀번호 해시 되돌리기 실패, 손으로 맞춰야 함: userId={}", user.getId(), e);
    }
  }

  @Override
  public void adminDeleteUser(Long userId, String actorKeycloakId) {
    User user = Objects.requireNonNull(transactionTemplate.execute(status -> {
      User found = findUser(userId);
      if (found.getKeycloakId().equals(actorKeycloakId)) {
        throw new UserException(UserResponse.CANNOT_DISABLE_OWN_ACCOUNT);
      }
      log.info("Admin이 사용자 강제 탈퇴 처리: userId={}, email={}", userId, found.getEmail());
      removeLocalUser(found);
      return found;
    }));
    revokedSubjects.revoke(user.getKeycloakId());
    userDeletionCleaner.cleanUp(user.getKeycloakId());

    log.info("사용자 강제 탈퇴 완료: {}", user.getEmail());
  }

  @Override
  public boolean deleteUnverified(Long userId) {
    User removed = transactionTemplate.execute(status -> {
      User found = userRepository.findByIdWithLock(userId).orElse(null);
      if (found == null || found.isEmailVerified()) {
        return null;
      }
      removeLocalUser(found);
      return found;
    });
    if (removed == null) {
      return false;
    }
    userDeletionCleaner.cleanUp(removed.getKeycloakId());
    log.info("기한이 지난 미인증 사용자 지움: userId={}", userId);
    return true;
  }

  // 탈퇴 · 강제 탈퇴의 DB 삭제와 탈퇴 기록(잔액은 가상 머니라 안 봄, 계좌 내역은 ON DELETE CASCADE)
  private void removeLocalUser(User user) {
    emailTokenRepository.deleteByUser(user);
    passwordResetTokenRepository.deleteByUser(user);

    // 계좌는 행 잠금 뒤 다시 읽은 지금 버전으로 지움
    List<Account> accounts = accountRepository.findByUserIdWithLock(user.getId());
    accountRepository.deleteAll(accounts);
    log.debug("사용자 계좌 삭제: userId={}, 계좌수={}", user.getId(), accounts.size());

    userRepository.delete(user);
    userDeletionCleaner.record(user.getKeycloakId());
  }

  // 비밀번호가 바뀐 사용자의 Keycloak 세션 종료(실패하면 로그만, 비밀번호는 이미 바뀜)
  private void logoutSessionsQuietly(String keycloakId) {
    try {
      keycloakService.logoutUserSessions(keycloakId);
    } catch (KeycloakException e) {
      log.error("비밀번호 변경 뒤 세션 종료 실패: keycloakId={}", keycloakId, e);
    }
  }

  private User findUser(Long userId) {
    return userRepository.findById(userId)
      .orElseThrow(() -> {
        log.warn("사용자 조회 실패 - ID 없음: {}", userId);
        return new UserException(UserResponse.USER_NOT_FOUND);
      });
  }
}
