package com.muscat.user.domain.user.service.impl;

import com.muscat.commonlib.util.Hashes;
import com.muscat.user.common.enums.response.KeycloakResponse;
import com.muscat.user.common.enums.response.UserResponse;
import com.muscat.user.common.enums.type.UserRole;
import com.muscat.user.common.exception.AuthenticationException;
import com.muscat.user.common.exception.KeycloakException;
import com.muscat.user.common.exception.UserException;
import com.muscat.user.common.util.RateLimitService;
import com.muscat.user.common.validation.NicknameRule;
import com.muscat.user.config.mail.MailService;
import com.muscat.user.domain.account.entity.Account;
import com.muscat.user.domain.account.repository.AccountRepository;
import com.muscat.user.domain.user.dto.request.UpdateProfileRequestDto;
import com.muscat.user.domain.user.dto.response.TokenResponseDto;
import com.muscat.user.domain.user.entity.EmailToken;
import com.muscat.user.domain.user.entity.PasswordResetToken;
import com.muscat.user.domain.user.entity.User;
import com.muscat.user.domain.user.mapper.UserMapper;
import com.muscat.user.domain.user.repository.EmailTokenRepository;
import com.muscat.user.domain.user.repository.PasswordResetTokenRepository;
import com.muscat.user.domain.user.repository.UserRepository;
import com.muscat.user.domain.user.service.KeycloakService;
import com.muscat.user.domain.user.service.UserDeletionCleaner;
import com.muscat.user.domain.user.service.UserService;
import com.muscat.user.infra.kafka.AccountEventProducer;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

// 사용자 · 인증(Keycloak 호출은 DB 트랜잭션 밖, 트랜잭션은 DB 를 쓰는 곳에만)
@Slf4j
@Service
@RequiredArgsConstructor
public class UserServiceImpl implements UserService {

  private final UserRepository userRepository;
  private final EmailTokenRepository emailTokenRepository;
  private final PasswordResetTokenRepository passwordResetTokenRepository;
  private final AccountRepository accountRepository;
  private final MailService mailService;
  private final KeycloakService keycloakService;
  private final PasswordEncoder passwordEncoder;
  private final UserMapper userMapper;
  private final RateLimitService rateLimitService;
  private final AccountEventProducer accountEventProducer;
  private final TransactionTemplate transactionTemplate;
  private final UserDeletionCleaner userDeletionCleaner;

  // 비밀번호 없는 사용자(구글)의 탈퇴 허용 로그인 시간(훔친 access token 만으로는 탈퇴 불가)
  private static final Duration REAUTH_WINDOW = Duration.ofMinutes(5);
  // 관리자 권한을 정하는 Keycloak realm role
  private static final String ADMIN_REALM_ROLE = "admin";

  @Value("${app.mail.verification.expiry-hours:24}")
  private int expiryHours;

  @Value("${app.mail.password-reset.expiry-minutes:30}")
  private int passwordResetExpiryMinutes;

  @Override
  public User registerUser(String email, String password, String nickname) {
    if (userRepository.existsByEmail(email)) {
      log.warn("회원가입 실패 - 이미 존재하는 이메일: {}", email);
      throw new UserException(UserResponse.EMAIL_ALREADY_EXISTS);
    }
    if (userRepository.existsByNickname(nickname)) {
      log.warn("회원가입 실패 - 이미 쓰는 닉네임: {}", nickname);
      throw new UserException(UserResponse.NICKNAME_ALREADY_EXISTS);
    }

    String keycloakId;

    try {
      keycloakId = keycloakService.createUser(email, password);
      log.info("Keycloak 사용자 생성 성공: {}", email);

    } catch (org.springframework.web.client.HttpClientErrorException.Conflict e) {
      // Keycloak 에만 있는 계정도 이미 가입된 이메일로 거절(구글 가입 등, 이메일 확인 없이 연결하면 남의 이메일로 인증된 계정을 얻음)
      log.warn("회원가입 실패 - Keycloak 에 이미 있는 이메일: {}", email);
      throw new UserException(UserResponse.EMAIL_ALREADY_EXISTS);

    } catch (UserException | KeycloakException e) {
      log.error("회원가입 실패: {}", e.getMessage(), e);
      throw e;
    } catch (Exception e) {
      log.error("회원가입 처리 중 예상치 못한 오류: {}", e.getMessage(), e);
      throw new UserException(UserResponse.INTERNAL_SERVER_ERROR);
    }

    try {
      User savedUser = Objects.requireNonNull(transactionTemplate.execute(status -> {
        User user = userMapper.createLocalUser(email, nickname, keycloakId);
        user.changePassword(passwordEncoder.encode(password));
        User saved = userRepository.save(user);
        createAndSendVerificationToken(saved);
        return saved;
      }));

      log.info("회원가입 성공: {}", email);
      return savedUser;

    } catch (Exception e) {
      log.error("로컬 DB 저장 중 오류: {}", e.getMessage(), e);
      deleteKeycloakUserQuietly(keycloakId);
      throw new UserException(UserResponse.INTERNAL_SERVER_ERROR);
    }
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
    } catch (Exception e) {
      log.error("Keycloak 사용자 삭제 실패 - Keycloak 계정이 남음: keycloakId={}", keycloakId, e);
    }
  }

  @Override
  @Transactional
  public User createUserFromKeycloak(String keycloakId, String email, String nickname, boolean emailVerified) {
    // 이미 로컬 DB에 존재하는지 확인
    if (userRepository.existsByEmail(email)) {
      log.warn("Keycloak 동기화 실패 - 이미 존재하는 이메일: {}", email);
      throw new UserException(UserResponse.EMAIL_ALREADY_EXISTS);
    }

    try {
      User user = userMapper.createLocalUser(email, availableNickname(nickname), keycloakId);
      // email_verified 클레임이 참일 때만 인증 상태(비밀번호는 비워 둠)
      if (emailVerified) {
        user.verifyEmail();
      }

      User savedUser = userRepository.save(user);
      log.info("Keycloak OAuth 사용자 동기화 완료: {}", email);

      return savedUser;

    } catch (Exception e) {
      log.error("Keycloak 사용자 동기화 중 오류: {}", e.getMessage(), e);
      throw new UserException(UserResponse.INTERNAL_SERVER_ERROR);
    }
  }

  @Override
  public TokenResponseDto login(String email, String password) {
    User user = userRepository.findByEmail(email)
      .orElseThrow(() -> {
        log.warn("로그인 실패 - 사용자 없음: {}", email);
        return new AuthenticationException(UserResponse.INVALID_CREDENTIALS);
      });

    // 비밀번호는 Keycloak 이 확인(틀린 시도가 Keycloak 잠금에 셈), 미인증 · 비활성 안내는 비밀번호 통과 뒤만(가입 여부 노출 방지)
    TokenResponseDto token;
    try {
      token = keycloakService.login(email, password);
    } catch (KeycloakException e) {
      throw loginRejection(user, email, password, e);
    }

    if (!user.isEmailVerified()) {
      log.warn("로그인 실패 - 이메일 미인증: {}", email);
      closeSessionQuietly(token.refreshToken());
      throw new UserException(UserResponse.EMAIL_NOT_VERIFIED);
    }

    if (!user.isEnabled()) {
      log.warn("로그인 실패 - 비활성 계정: {}", email);
      closeSessionQuietly(token.refreshToken());
      throw new UserException(UserResponse.ACCOUNT_DISABLED);
    }

    log.info("로그인 성공: {}", email);
    recordLastLoginQuietly(user);

    return token;
  }

  // Keycloak 로그인 거절을 사용자 응답으로(비활성 계정은 로컬 해시로 비밀번호가 맞을 때만 비활성 안내)
  private RuntimeException loginRejection(User user, String email, String password, KeycloakException e) {
    if (KeycloakResponse.LOGIN_ACCOUNT_DISABLED.name().equals(e.getErrorCode())) {
      boolean passwordMatches = user.getPasswordHash() != null && passwordEncoder.matches(password, user.getPasswordHash());
      log.warn("로그인 실패 - 비활성 계정(비밀번호 {}): {}", passwordMatches ? "일치" : "불일치", email);
      return new UserException(passwordMatches ? UserResponse.ACCOUNT_DISABLED : UserResponse.INVALID_CREDENTIALS);
    }
    if (KeycloakResponse.LOGIN_REJECTED.name().equals(e.getErrorCode())) {
      log.warn("로그인 실패 - 비밀번호 불일치 또는 잠금: {}", email);
      return new UserException(UserResponse.INVALID_CREDENTIALS);
    }
    return e;
  }

  // 로그인을 막은 사용자에게 방금 발급한 세션 종료(실패하면 로그만, 응답은 막은 까닭 그대로)
  private void closeSessionQuietly(String refreshToken) {
    try {
      keycloakService.logout(refreshToken);
    } catch (RuntimeException e) {
      log.warn("막은 로그인의 세션 종료 실패: {}", e.getMessage());
    }
  }

  // 마지막 로그인 시각 기록(실패해도 발급한 토큰은 그대로)
  private void recordLastLoginQuietly(User user) {
    try {
      userRepository.updateLastLoginAt(user.getId(), LocalDateTime.now());
    } catch (RuntimeException e) {
      log.warn("마지막 로그인 시각 기록 실패: userId={}, error={}", user.getId(), e.getMessage());
    }
  }

  @Override
  public TokenResponseDto refreshToken(String refreshToken) {
    log.info("토큰 갱신 요청");

    try {
      TokenResponseDto tokens = keycloakService.refreshToken(refreshToken);
      log.info("토큰 갱신 성공");
      return tokens;
    } catch (Exception e) {
      log.error("토큰 갱신 실패: {}", e.getMessage());
      throw e;
    }
  }

  @Override
  public void logout(String refreshToken) {
    keycloakService.logout(refreshToken);
  }

  @Override
  public TokenResponseDto exchangeGoogleCode(String code, String codeVerifier, String redirectUri) {
    return keycloakService.exchangePkceCode(code, codeVerifier, redirectUri);
  }

  @Override
  @Transactional
  public User getOrCreateProfile(String keycloakId, String email, String nickname, boolean emailVerified) {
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
      if (userRepository.existsByEmail(email)) {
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
      } else if (authTime == null || authTime.isBefore(Instant.now().minus(REAUTH_WINDOW))) {
        log.warn("계정 삭제 실패 - 다시 로그인 필요: keycloakId={}", keycloakId);
        throw new UserException(UserResponse.REAUTH_REQUIRED);
      }

      removeLocalUser(user);
    });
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

    // Keycloak 과 로컬 해시를 같이 변경(탈퇴 · 비밀번호 변경 확인이 로컬 해시를 봄)
    try {
      keycloakService.resetPassword(user.getKeycloakId(), newPassword);
    } catch (Exception e) {
      log.error("Keycloak 비밀번호 변경 실패: keycloakId={}", keycloakId, e);
      throw new UserException(UserResponse.PASSWORD_CHANGE_FAILED);
    }

    user.changePassword(passwordEncoder.encode(newPassword));
    userRepository.save(user);
    logoutSessionsQuietly(user.getKeycloakId());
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
      if (userRepository.existsByNickname(request.getNickname()) &&
        !request.getNickname().equals(user.getNickname())) {
        log.warn("프로필 수정 실패 - 닉네임 중복: {}", request.getNickname());
        throw new UserException(UserResponse.NICKNAME_ALREADY_EXISTS);
      }
      user.changeNickname(request.getNickname());
    }

    User updatedUser = userRepository.save(user);
    log.debug("프로필 수정 완료: keycloakId={}", keycloakId);

    return updatedUser;
  }


  @Override
  public User verifyEmail(String token) {
    EmailToken emailToken = emailTokenRepository.findByTokenWithUser(Hashes.sha256Hex(token))
      .orElseThrow(() -> {
        log.warn("유효하지 않은 이메일 인증 토큰");
        return new UserException(UserResponse.EMAIL_TOKEN_INVALID);
      });

    if (emailToken.isExpired()) {
      log.warn("만료된 이메일 인증 토큰: userId={}", emailToken.getUser().getId());
      throw new UserException(UserResponse.EMAIL_TOKEN_EXPIRED);
    }

    User user = emailToken.getUser();
    markKeycloakEmailVerified(user);

    // 다시 읽은 사용자에 이메일 인증만 표시(Keycloak 호출 중 바뀐 활성 상태 등 유지)
    User verifiedUser = Objects.requireNonNull(transactionTemplate.execute(status -> {
      User current = findById(user.getId());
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
    } catch (Exception e) {
      log.error("Keycloak 이메일 인증 표시 실패: keycloakId={}", user.getKeycloakId(), e);
      throw new UserException(UserResponse.EMAIL_VERIFY_FAILED);
    }
  }

  @Override
  @Transactional
  public void resendVerificationEmail(String email) {
    // Rate limiting 체크
    if (!rateLimitService.tryAcquire(email)) {
      long remainingSeconds = rateLimitService.getRemainingWaitSeconds(email);
      log.warn("인증 이메일 재발송 Rate limit 초과: email={}, 남은 대기 시간: {}초", email, remainingSeconds);
      throw new UserException(UserResponse.RATE_LIMIT_EXCEEDED);
    }

    // 가입 · 인증 여부 숨김(보낼 사람에게만 보내고 나머지도 같은 응답)
    Optional<User> user = userRepository.findByEmail(email);
    if (user.isEmpty() || user.get().isEmailVerified()) {
      log.info("인증 메일 재발송 대상 아님(없는 사용자 또는 인증됨): {}", email);
      return;
    }

    createAndSendVerificationToken(user.get());
    log.debug("이메일 재발송 완료: {}", email);
  }

  @Override
  @Transactional
  public void requestPasswordReset(String email) {
    // Rate limiting 체크
    if (!rateLimitService.tryAcquire(email)) {
      long remainingSeconds = rateLimitService.getRemainingWaitSeconds(email);
      log.warn("비밀번호 재설정 요청 Rate limit 초과: email={}, 남은 대기 시간: {}초", email, remainingSeconds);
      throw new UserException(UserResponse.RATE_LIMIT_EXCEEDED);
    }

    // 가입 여부 숨김(인증된 사용자에게만 보내고 나머지도 같은 응답)
    Optional<User> user = userRepository.findByEmail(email);
    if (user.isEmpty() || !user.get().isEmailVerified()) {
      log.info("비밀번호 재설정 메일 대상 아님(없는 사용자 또는 미인증): {}", email);
      return;
    }

    createAndSendPasswordResetToken(user.get());
    log.info("비밀번호 재설정 이메일 발송 완료: {}", email);
  }

  @Override
  public void resetPassword(String token, String newPassword) {
    PasswordResetToken resetToken = passwordResetTokenRepository.findByTokenWithUser(Hashes.sha256Hex(token))
      .orElseThrow(() -> {
        log.warn("유효하지 않은 비밀번호 재설정 토큰");
        return new UserException(UserResponse.PASSWORD_RESET_TOKEN_INVALID);
      });

    if (!resetToken.isValid()) {
      log.warn("만료되었거나 이미 사용된 비밀번호 재설정 토큰: userId={}", resetToken.getUser().getId());
      throw new UserException(UserResponse.PASSWORD_RESET_TOKEN_EXPIRED);
    }

    User user = resetToken.getUser();

    // Keycloak에서 비밀번호 변경
    try {
      keycloakService.resetPassword(user.getKeycloakId(), newPassword);
      log.info("Keycloak 비밀번호 재설정 성공: {}", user.getEmail());
    } catch (Exception e) {
      log.error("Keycloak 비밀번호 재설정 실패: {}", user.getEmail(), e);
      throw new UserException(UserResponse.PASSWORD_RESET_FAILED);
    }

    // 로컬 해시와 토큰 사용 표시를 한 트랜잭션에
    transactionTemplate.executeWithoutResult(status -> {
      user.changePassword(passwordEncoder.encode(newPassword));
      userRepository.save(user);
      resetToken.markAsUsed();
      passwordResetTokenRepository.save(resetToken);
    });
    logoutSessionsQuietly(user.getKeycloakId());

    log.info("비밀번호 재설정 완료: {}", user.getEmail());
  }

  // 탈퇴 · 강제 탈퇴의 DB 삭제와 탈퇴 기록(잔액은 가상 머니라 안 봄, 계좌마다 삭제 이벤트, 계좌 내역은 ON DELETE CASCADE)
  private void removeLocalUser(User user) {
    emailTokenRepository.deleteByUser(user);
    passwordResetTokenRepository.deleteByUser(user);

    // 계좌는 행 잠금 뒤 다시 읽은 지금 버전으로 지움
    List<Account> accounts = accountRepository.findByUserIdWithLock(user.getId());
    accounts.forEach(account -> accountEventProducer.publishAccountDeleted(account, "회원 탈퇴"));
    accountRepository.deleteAll(accounts);
    log.debug("사용자 계좌 삭제: userId={}, 계좌수={}", user.getId(), accounts.size());

    userRepository.delete(user);
    userDeletionCleaner.record(user.getKeycloakId());
  }

  // 비밀번호가 바뀐 사용자의 Keycloak 세션 종료(실패하면 로그만, 비밀번호는 이미 바뀜)
  private void logoutSessionsQuietly(String keycloakId) {
    try {
      keycloakService.logoutUserSessions(keycloakId);
    } catch (Exception e) {
      log.error("비밀번호 변경 뒤 세션 종료 실패: keycloakId={}", keycloakId, e);
    }
  }

  // 이메일 인증 토큰 생성 및 발송(메일에는 원문, DB 에는 SHA-256)
  private void createAndSendVerificationToken(User user) {
    emailTokenRepository.deleteByUser(user);

    String rawToken = UUID.randomUUID().toString();
    EmailToken token = new EmailToken();
    token.setToken(Hashes.sha256Hex(rawToken));
    token.setUser(user);
    token.setExpiryDate(LocalDateTime.now().plusHours(expiryHours));

    emailTokenRepository.save(token);

    try {
      mailService.sendVerificationEmail(user.getEmail(), rawToken);
      log.debug("이메일 인증 메일 발송 성공: {}", user.getEmail());
    } catch (Exception e) {
      log.warn("이메일 발송 실패했지만 사용자 등록은 성공: {}", user.getEmail(), e);
    }
  }

  // 비밀번호 재설정 토큰 생성 및 발송(메일에는 원문, DB 에는 SHA-256)
  private void createAndSendPasswordResetToken(User user) {
    passwordResetTokenRepository.deleteByUser(user);

    String rawToken = UUID.randomUUID().toString();
    PasswordResetToken token = new PasswordResetToken();
    token.setToken(Hashes.sha256Hex(rawToken));
    token.setUser(user);
    token.setExpiryDate(LocalDateTime.now().plusMinutes(passwordResetExpiryMinutes));

    passwordResetTokenRepository.save(token);

    try {
      mailService.sendPasswordResetEmail(user.getEmail(), rawToken);
      log.debug("비밀번호 재설정 메일 발송 성공: {}", user.getEmail());
    } catch (Exception e) {
      log.warn("비밀번호 재설정 이메일 발송 실패: {}", user.getEmail(), e);
    }
  }

  // 관리자 API

  @Override
  @Transactional(readOnly = true)
  public Page<User> getAllUsers(Pageable pageable) {
    return userRepository.findAll(pageable);
  }

  @Override
  @Transactional(readOnly = true)
  public User findById(Long userId) {
    return userRepository.findById(userId)
      .orElseThrow(() -> {
        log.warn("사용자 조회 실패 - ID 없음: {}", userId);
        return new UserException(UserResponse.USER_NOT_FOUND);
      });
  }

  @Override
  public User updateUserRole(Long userId, UserRole role, String actorKeycloakId) {
    User user = findById(userId);
    if (user.getKeycloakId().equals(actorKeycloakId)) {
      throw new UserException(UserResponse.CANNOT_CHANGE_OWN_ROLE);
    }

    log.info("사용자 역할 변경: userId={}, oldRole={}, newRole={}",
      userId, user.getRole(), role);

    if (role == UserRole.ADMIN) {
      keycloakService.assignRealmRole(user.getKeycloakId(), ADMIN_REALM_ROLE);
    } else {
      keycloakService.removeRealmRole(user.getKeycloakId(), ADMIN_REALM_ROLE);
      keycloakService.logoutUserSessions(user.getKeycloakId());
    }

    user.changeRole(role);
    return userRepository.save(user);
  }

  @Override
  public User updateUserEnabled(Long userId, boolean enabled) {
    User user = findById(userId);

    log.info("사용자 활성화 상태 변경: userId={}, oldEnabled={}, newEnabled={}",
      userId, user.isEnabled(), enabled);

    // Keycloak 도 비활성(이미 받은 refresh token 으로 새 토큰 발급 차단)
    try {
      keycloakService.setEnabled(user.getKeycloakId(), enabled);
    } catch (Exception e) {
      log.error("Keycloak 활성화 상태 변경 실패: userId={}", userId, e);
      throw new UserException(UserResponse.INTERNAL_SERVER_ERROR);
    }

    user.changeEnabledStatus(enabled);
    return userRepository.save(user);
  }

  @Override
  @Transactional(readOnly = true)
  public long countTotalUsers() {
    return userRepository.count();
  }

  @Override
  @Transactional(readOnly = true)
  public long countActiveUsers() {
    return userRepository.countByEnabled(true);
  }

  @Override
  @Transactional(readOnly = true)
  public long countAdminUsers() {
    return userRepository.countByRole(UserRole.ADMIN);
  }

  @Override
  @Transactional
  public User adminUpdateNickname(Long userId, String nickname) {
    User user = findById(userId);

    log.info("Admin이 사용자 닉네임 강제 변경: userId={}, oldNickname={}, newNickname={}",
      userId, user.getNickname(), nickname);

    if (!nickname.equals(user.getNickname()) && userRepository.existsByNickname(nickname)) {
      throw new UserException(UserResponse.NICKNAME_ALREADY_EXISTS);
    }
    user.changeNickname(nickname);
    return userRepository.save(user);
  }

  @Override
  public void adminUpdatePassword(Long userId, String newPassword) {
    User user = findById(userId);

    log.info("Admin이 사용자 비밀번호 강제 변경: userId={}, email={}",
      userId, user.getEmail());

    // Keycloak 비밀번호 변경
    try {
      keycloakService.resetPassword(user.getKeycloakId(), newPassword);
      log.info("Keycloak 비밀번호 재설정 성공: {}", user.getEmail());
    } catch (Exception e) {
      log.error("Keycloak 비밀번호 재설정 실패: {}", user.getEmail(), e);
      throw new UserException(UserResponse.INTERNAL_SERVER_ERROR);
    }

    // 로컬 DB 비밀번호 해시 업데이트
    user.changePassword(passwordEncoder.encode(newPassword));
    userRepository.save(user);
    logoutSessionsQuietly(user.getKeycloakId());

    log.info("사용자 비밀번호 강제 변경 완료: {}", user.getEmail());
  }

  @Override
  public User adminVerifyEmail(Long userId) {
    User user = findById(userId);

    log.info("Admin이 사용자 이메일 강제 인증: userId={}, email={}",
      userId, user.getEmail());

    markKeycloakEmailVerified(user);

    User verifiedUser = Objects.requireNonNull(transactionTemplate.execute(status -> {
      User current = findById(userId);
      current.verifyEmail();
      // 이메일 인증 토큰 삭제 (있다면)
      emailTokenRepository.deleteByUser(current);
      return userRepository.save(current);
    }));
    log.info("사용자 이메일 강제 인증 완료: {}", user.getEmail());

    return verifiedUser;
  }

  @Override
  public void adminDeleteUser(Long userId) {
    User user = Objects.requireNonNull(transactionTemplate.execute(status -> {
      User found = findById(userId);
      log.info("Admin이 사용자 강제 탈퇴 처리: userId={}, email={}", userId, found.getEmail());
      removeLocalUser(found);
      return found;
    }));
    userDeletionCleaner.cleanUp(user.getKeycloakId());

    log.info("사용자 강제 탈퇴 완료: {}", user.getEmail());
  }

}
