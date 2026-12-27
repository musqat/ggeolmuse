package com.muscat.user.domain.user.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willDoNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.muscat.commonlib.util.Hashes;
import com.muscat.user.common.enums.response.KeycloakResponse;
import com.muscat.user.common.enums.response.UserResponse;
import com.muscat.user.common.enums.type.AuthType;
import com.muscat.user.common.enums.type.UserRole;
import com.muscat.user.common.exception.KeycloakException;
import com.muscat.user.common.exception.UserException;
import com.muscat.user.config.mail.MailService;
import com.muscat.user.domain.user.entity.EmailToken;
import com.muscat.user.domain.user.entity.PasswordResetToken;
import com.muscat.user.domain.user.entity.User;
import com.muscat.user.domain.user.repository.EmailTokenRepository;
import com.muscat.user.domain.user.repository.UserRepository;
import com.muscat.user.domain.user.service.KeycloakService;
import com.muscat.user.domain.user.service.support.RateLimitService;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.slf4j.LoggerFactory;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;

@ExtendWith(MockitoExtension.class)
@DisplayName("이메일 인증 · 비밀번호 재설정 단위 테스트")
class UserEmailServiceImplTest {

  @Mock
  private UserRepository userRepository;

  @Mock
  private EmailTokenRepository emailTokenRepository;

  @Mock
  private com.muscat.user.domain.user.repository.PasswordResetTokenRepository passwordResetTokenRepository;

  @Mock
  private MailService mailService;

  @Mock
  private KeycloakService keycloakService;

  @Mock
  private PasswordEncoder passwordEncoder;

  @Mock
  private RateLimitService rateLimitService;

  @org.mockito.Spy
  private org.springframework.transaction.support.TransactionTemplate transactionTemplate =
    new org.springframework.transaction.support.TransactionTemplate(
      org.mockito.Mockito.mock(org.springframework.transaction.PlatformTransactionManager.class));

  @Spy
  private Clock clock = Clock.systemDefaultZone();

  @InjectMocks
  private UserEmailServiceImpl userEmailService;

  private String testEmail;
  private String testPassword;
  private String testNickname;
  private String keycloakId;
  private User testUser;

  @BeforeEach
  void setUp() {
    testEmail = "test@example.com";
    testPassword = "password123";
    testNickname = "TestUser";
    keycloakId = "keycloak-123";

    testUser = User.builder()
      .id(1L)
      .email(testEmail)
      .nickname(testNickname)
      .keycloakId(keycloakId)
      .passwordHash("$2a$10$encodedPassword")
      .provider(AuthType.LOCAL)
      .role(UserRole.USER)
      .emailVerified(true)
      .enabled(true)
      .build();
    lenient().when(userRepository.findByIdWithLock(1L)).thenReturn(Optional.of(testUser));

    ReflectionTestUtils.setField(userEmailService, "expiryHours", 24);
  }

  @Nested
  @DisplayName("이메일 인증 테스트")
  class EmailVerificationTests {

    @Test
    @DisplayName("정상적으로 이메일이 인증된다")
    void verifyEmail_Success() {
      // given
      String token = UUID.randomUUID().toString();
      EmailToken emailToken = new EmailToken();
      ReflectionTestUtils.setField(emailToken, "token", Hashes.sha256Hex(token));
      ReflectionTestUtils.setField(emailToken, "user", testUser);
      ReflectionTestUtils.setField(emailToken, "expiryDate", LocalDateTime.now().plusHours(24));

      ReflectionTestUtils.setField(testUser, "emailVerified", false);

      given(emailTokenRepository.findByTokenWithUser(Hashes.sha256Hex(token))).willReturn(Optional.of(emailToken));
      given(userRepository.findByIdWithLock(1L)).willReturn(Optional.of(testUser));
      given(userRepository.save(testUser)).willReturn(testUser);

      // when
      User result = userEmailService.verifyEmail(token);

      // then
      assertThat(result.isEmailVerified()).isTrue();
      verify(keycloakService).markEmailVerified(keycloakId);
      verify(emailTokenRepository).delete(emailToken);
      verify(userRepository).save(testUser);
    }

    @Test
    @DisplayName("Keycloak 에 인증 표시를 못 하면 DB 인증 없이 실패하고 이메일 인증 토큰은 남는다")
    void verifyEmail_KeycloakFails_KeepsToken() {
      String token = UUID.randomUUID().toString();
      EmailToken emailToken = new EmailToken();
      ReflectionTestUtils.setField(emailToken, "token", Hashes.sha256Hex(token));
      ReflectionTestUtils.setField(emailToken, "user", testUser);
      ReflectionTestUtils.setField(emailToken, "expiryDate", LocalDateTime.now().plusHours(24));
      ReflectionTestUtils.setField(testUser, "emailVerified", false);
      given(emailTokenRepository.findByTokenWithUser(Hashes.sha256Hex(token))).willReturn(Optional.of(emailToken));
      doThrow(new KeycloakException(KeycloakResponse.API_ERROR)).when(keycloakService).markEmailVerified(keycloakId);

      assertThatThrownBy(() -> userEmailService.verifyEmail(token))
        .isInstanceOf(UserException.class)
        .hasMessage(UserResponse.EMAIL_VERIFY_FAILED.getMessage());

      assertThat(testUser.isEmailVerified()).isFalse();
      verify(emailTokenRepository, never()).delete(any(EmailToken.class));
      verify(userRepository, never()).save(any(User.class));
    }

    @Test
    @DisplayName("유효하지 않은 토큰이면 예외가 발생한다")
    void verifyEmail_InvalidToken_ThrowsException() {
      // given
      String invalidToken = "invalid-token";
      given(emailTokenRepository.findByTokenWithUser(Hashes.sha256Hex(invalidToken))).willReturn(Optional.empty());

      // when & then
      assertThatThrownBy(() ->
        userEmailService.verifyEmail(invalidToken)
      ).isInstanceOf(UserException.class)
        .hasMessage(UserResponse.EMAIL_TOKEN_INVALID.getMessage());

      verify(userRepository, never()).save(any(User.class));
    }

    @Test
    @DisplayName("만료된 토큰이면 예외가 발생한다")
    void verifyEmail_ExpiredToken_ThrowsException() {
      // given
      String token = UUID.randomUUID().toString();
      EmailToken emailToken = new EmailToken();
      ReflectionTestUtils.setField(emailToken, "token", Hashes.sha256Hex(token));
      ReflectionTestUtils.setField(emailToken, "user", testUser);
      ReflectionTestUtils.setField(emailToken, "expiryDate", LocalDateTime.now().minusHours(1)); // Expired

      given(emailTokenRepository.findByTokenWithUser(Hashes.sha256Hex(token))).willReturn(Optional.of(emailToken));

      // when & then
      assertThatThrownBy(() ->
        userEmailService.verifyEmail(token)
      ).isInstanceOf(UserException.class)
        .hasMessage(UserResponse.EMAIL_TOKEN_EXPIRED.getMessage());

      verify(userRepository, never()).save(any(User.class));
    }
  }

  @Nested
  @DisplayName("이메일 재발송 테스트")
  class ResendVerificationEmailTests {

    @Test
    @DisplayName("정상적으로 인증 이메일이 재발송된다")
    void resendVerificationEmail_Success() {
      // given
      given(rateLimitService.tryAcquire(RateLimitService.Mail.VERIFICATION, testEmail)).willReturn(true);
      ReflectionTestUtils.setField(testUser, "emailVerified", false);

      given(userRepository.findByEmailIgnoreCase(testEmail)).willReturn(Optional.of(testUser));
      given(emailTokenRepository.save(any(EmailToken.class))).willReturn(new EmailToken());

      // when
      userEmailService.resendVerificationEmail(testEmail);

      // then
      verify(emailTokenRepository).deleteByUser(testUser);
      verify(emailTokenRepository).save(any(EmailToken.class));
      verify(mailService).sendVerificationEmail(eq(testEmail), anyString());
    }

    @Test
    @DisplayName("이미 인증된 사용자면 같은 응답으로 끝내고 메일을 보내지 않는다(인증 여부를 드러내지 않는다)")
    void resendVerificationEmail_AlreadyVerified_SilentlyEnds() {
      // given
      given(rateLimitService.tryAcquire(RateLimitService.Mail.VERIFICATION, testEmail)).willReturn(true);
      ReflectionTestUtils.setField(testUser, "emailVerified", true);
      given(userRepository.findByEmailIgnoreCase(testEmail)).willReturn(Optional.of(testUser));

      // when
      userEmailService.resendVerificationEmail(testEmail);

      // then
      verify(emailTokenRepository, never()).save(any(EmailToken.class));
      verify(mailService, never()).sendVerificationEmail(anyString(), anyString());
    }

    @Test
    @DisplayName("없는 사용자여도 같은 응답으로 끝내고 메일을 보내지 않는다(가입 여부를 드러내지 않는다)")
    void resendVerificationEmail_UserNotFound_SilentlyEnds() {
      // given
      given(rateLimitService.tryAcquire(RateLimitService.Mail.VERIFICATION, testEmail)).willReturn(true);
      given(userRepository.findByEmailIgnoreCase(testEmail)).willReturn(Optional.empty());

      // when
      userEmailService.resendVerificationEmail(testEmail);

      // then
      verify(mailService, never()).sendVerificationEmail(anyString(), anyString());
    }

    @Test
    @DisplayName("이메일 토큰 생성 시 기존 토큰이 삭제된다")
    void resendVerificationEmail_DeletesExistingToken() {
      // given
      given(rateLimitService.tryAcquire(RateLimitService.Mail.VERIFICATION, testEmail)).willReturn(true);
      ReflectionTestUtils.setField(testUser, "emailVerified", false);

      given(userRepository.findByEmailIgnoreCase(testEmail)).willReturn(Optional.of(testUser));
      given(emailTokenRepository.save(any(EmailToken.class))).willReturn(new EmailToken());

      // when
      userEmailService.resendVerificationEmail(testEmail);

      // then
      verify(emailTokenRepository).deleteByUser(testUser);
    }
  }

  @Nested
  @DisplayName("관리자 API 테스트")
  class AdminApiTests {

    @Test
    @DisplayName("관리자가 사용자 이메일을 강제 인증한다")
    void adminVerifyEmail_Success() {
      // given
      Long userId = 1L;
      ReflectionTestUtils.setField(testUser, "emailVerified", false);

      given(userRepository.findById(userId)).willReturn(Optional.of(testUser));
      given(userRepository.findByIdWithLock(userId)).willReturn(Optional.of(testUser));
      given(userRepository.save(testUser)).willReturn(testUser);
      willDoNothing().given(emailTokenRepository).deleteByUser(testUser);

      // when
      User result = userEmailService.adminVerifyEmail(userId);

      // then
      assertThat(result.isEmailVerified()).isTrue();
      verify(keycloakService).markEmailVerified(keycloakId);
      verify(emailTokenRepository).deleteByUser(testUser);
      verify(userRepository).save(testUser);
    }

    @Test
    @DisplayName("관리자 강제 인증도 Keycloak 에 인증 표시를 못 하면 DB 인증 없이 실패한다")
    void adminVerifyEmail_KeycloakFails_Throws() {
      ReflectionTestUtils.setField(testUser, "emailVerified", false);
      given(userRepository.findById(1L)).willReturn(Optional.of(testUser));
      doThrow(new KeycloakException(KeycloakResponse.API_ERROR)).when(keycloakService).markEmailVerified(keycloakId);

      assertThatThrownBy(() -> userEmailService.adminVerifyEmail(1L))
        .isInstanceOf(UserException.class)
        .hasMessage(UserResponse.EMAIL_VERIFY_FAILED.getMessage());

      assertThat(testUser.isEmailVerified()).isFalse();
      verify(userRepository, never()).save(any(User.class));
    }
  }

  @Nested
  @DisplayName("비밀번호 재설정 테스트")
  class PasswordResetTests {

    @Test
    @DisplayName("비밀번호 재설정을 요청한다")
    void requestPasswordReset_Success() {
      // given
      ReflectionTestUtils.setField(testUser, "emailVerified", true);
      given(rateLimitService.tryAcquire(RateLimitService.Mail.PASSWORD_RESET, testEmail)).willReturn(true);
      given(userRepository.findByEmailIgnoreCase(testEmail)).willReturn(Optional.of(testUser));

      // when
      userEmailService.requestPasswordReset(testEmail);

      // then
      verify(userRepository).findByEmailIgnoreCase(testEmail);
      verify(rateLimitService).tryAcquire(RateLimitService.Mail.PASSWORD_RESET, testEmail);
      verify(passwordResetTokenRepository, never()).deleteByUser(any());
    }

    @Test
    @DisplayName("이메일 미인증 사용자는 같은 응답으로 끝내고 재설정 메일을 보내지 않는다")
    void requestPasswordReset_UnverifiedEmail_SilentlyEnds() {
      // given
      ReflectionTestUtils.setField(testUser, "emailVerified", false);
      given(rateLimitService.tryAcquire(RateLimitService.Mail.PASSWORD_RESET, testEmail)).willReturn(true);
      given(userRepository.findByEmailIgnoreCase(testEmail)).willReturn(Optional.of(testUser));

      // when
      userEmailService.requestPasswordReset(testEmail);

      // then
      verify(passwordResetTokenRepository, never()).save(any(PasswordResetToken.class));
      verify(mailService, never()).sendPasswordResetEmail(anyString(), anyString());
    }

    @Test
    @DisplayName("Rate limit 초과 시 예외 발생")
    void requestPasswordReset_RateLimitExceeded_ThrowsException() {
      // given
      given(rateLimitService.tryAcquire(RateLimitService.Mail.PASSWORD_RESET, testEmail)).willReturn(false);
      given(rateLimitService.getRemainingWaitSeconds(RateLimitService.Mail.PASSWORD_RESET, testEmail)).willReturn(30L);

      // when & then
      assertThatThrownBy(() -> userEmailService.requestPasswordReset(testEmail))
        .isInstanceOf(UserException.class)
        .hasMessage(UserResponse.RATE_LIMIT_EXCEEDED.getMessage());
    }

    @Test
    @DisplayName("유효한 토큰으로 비밀번호를 재설정한다")
    void resetPassword_Success() {
      // given
      String token = "valid-reset-token";
      String newPassword = "newPassword123";

      PasswordResetToken resetToken = new PasswordResetToken();
      ReflectionTestUtils.setField(resetToken, "token", Hashes.sha256Hex(token));
      ReflectionTestUtils.setField(resetToken, "user", testUser);
      ReflectionTestUtils.setField(resetToken, "expiryDate", LocalDateTime.now().plusMinutes(30));
      ReflectionTestUtils.setField(resetToken, "used", false);

      given(passwordResetTokenRepository.findByTokenWithUserForUpdate(Hashes.sha256Hex(token))).willReturn(
        Optional.of(resetToken));
      given(passwordEncoder.encode(newPassword)).willReturn("$2a$10$encodedNewPassword");
      given(passwordResetTokenRepository.save(resetToken)).willReturn(resetToken);
      given(userRepository.save(testUser)).willReturn(testUser);
      willDoNothing().given(keycloakService).resetPassword(keycloakId, newPassword);

      // when
      userEmailService.resetPassword(token, newPassword);

      // then
      verify(keycloakService).resetPassword(keycloakId, newPassword);
      verify(passwordEncoder).encode(newPassword);
      verify(userRepository).save(testUser);
      verify(passwordResetTokenRepository).save(resetToken);
      verify(passwordResetTokenRepository).deleteByUser(testUser);
      verify(keycloakService).logoutUserSessions(keycloakId);
    }

    @Test
    @DisplayName("유효하지 않은 토큰으로 재설정 시 예외 발생")
    void resetPassword_InvalidToken_ThrowsException() {
      // given
      String invalidToken = "invalid-token";
      given(passwordResetTokenRepository.findByTokenWithUserForUpdate(Hashes.sha256Hex(invalidToken))).willReturn(
        Optional.empty());

      // when & then
      assertThatThrownBy(() -> userEmailService.resetPassword(invalidToken, "newPassword"))
        .isInstanceOf(UserException.class)
        .hasMessage(UserResponse.PASSWORD_RESET_TOKEN_INVALID.getMessage());
    }

    @Test
    @DisplayName("만료된 토큰으로 재설정 시 예외 발생")
    void resetPassword_ExpiredToken_ThrowsException() {
      // given
      String token = "expired-token";

      PasswordResetToken resetToken = new PasswordResetToken();
      ReflectionTestUtils.setField(resetToken, "token", Hashes.sha256Hex(token));
      ReflectionTestUtils.setField(resetToken, "user", testUser);
      ReflectionTestUtils.setField(resetToken, "expiryDate", LocalDateTime.now().minusMinutes(1)); // 만료됨
      ReflectionTestUtils.setField(resetToken, "used", false);

      given(passwordResetTokenRepository.findByTokenWithUserForUpdate(Hashes.sha256Hex(token))).willReturn(
        Optional.of(resetToken));

      // when & then
      assertThatThrownBy(() -> userEmailService.resetPassword(token, "newPassword"))
        .isInstanceOf(UserException.class)
        .hasMessage(UserResponse.PASSWORD_RESET_TOKEN_EXPIRED.getMessage());
    }

    @Test
    @DisplayName("이미 사용된 토큰으로 재설정 시 예외 발생")
    void resetPassword_UsedToken_ThrowsException() {
      // given
      String token = "used-token";

      PasswordResetToken resetToken = new PasswordResetToken();
      ReflectionTestUtils.setField(resetToken, "token", Hashes.sha256Hex(token));
      ReflectionTestUtils.setField(resetToken, "user", testUser);
      ReflectionTestUtils.setField(resetToken, "expiryDate", LocalDateTime.now().plusMinutes(30));
      ReflectionTestUtils.setField(resetToken, "used", true); // 이미 사용됨

      given(passwordResetTokenRepository.findByTokenWithUserForUpdate(Hashes.sha256Hex(token))).willReturn(
        Optional.of(resetToken));

      // when & then
      assertThatThrownBy(() -> userEmailService.resetPassword(token, "newPassword"))
        .isInstanceOf(UserException.class)
        .hasMessage(UserResponse.PASSWORD_RESET_TOKEN_EXPIRED.getMessage());
    }
  }

  @Nested
  @DisplayName("실패 경로")
  class FailureTests {

    private PasswordResetToken validResetToken(String token) {
      PasswordResetToken resetToken = new PasswordResetToken();
      ReflectionTestUtils.setField(resetToken, "token", Hashes.sha256Hex(token));
      ReflectionTestUtils.setField(resetToken, "user", testUser);
      ReflectionTestUtils.setField(resetToken, "expiryDate", LocalDateTime.now().plusMinutes(30));
      ReflectionTestUtils.setField(resetToken, "used", false);
      return resetToken;
    }

    @Test
    @DisplayName("인증 메일 재발송이 1분 안에 다시 오면 사용자를 찾지 않고 막는다")
    void resendVerification_RateLimited() {
      given(rateLimitService.tryAcquire(RateLimitService.Mail.VERIFICATION, testEmail)).willReturn(false);
      given(rateLimitService.getRemainingWaitSeconds(RateLimitService.Mail.VERIFICATION, testEmail)).willReturn(42L);

      assertThatThrownBy(() -> userEmailService.resendVerificationEmail(testEmail))
        .isInstanceOf(UserException.class)
        .hasMessage(UserResponse.RATE_LIMIT_EXCEEDED.getMessage());
      verify(userRepository, never()).findByEmailIgnoreCase(anyString());
    }

    @Test
    @DisplayName("없는 이메일로 비밀번호 재설정을 요청해도 같은 응답으로 끝내고 메일을 보내지 않는다")
    void requestPasswordReset_UserNotFound_SilentlyEnds() {
      given(rateLimitService.tryAcquire(RateLimitService.Mail.PASSWORD_RESET, testEmail)).willReturn(true);
      given(userRepository.findByEmailIgnoreCase(testEmail)).willReturn(Optional.empty());

      userEmailService.requestPasswordReset(testEmail);

      verify(passwordResetTokenRepository, never()).save(any(PasswordResetToken.class));
      verify(mailService, never()).sendPasswordResetEmail(anyString(), anyString());
    }

    @Test
    @DisplayName("Keycloak 비밀번호 재설정이 실패하면 DB 비밀번호와 토큰을 그대로 둔다")
    void resetPassword_KeycloakFails_KeepsLocalState() {
      PasswordResetToken resetToken = validResetToken("reset-token");
      given(passwordResetTokenRepository.findByTokenWithUserForUpdate(Hashes.sha256Hex("reset-token"))).willReturn(Optional.of(resetToken));
      doThrow(new KeycloakException(KeycloakResponse.API_ERROR)).when(keycloakService).resetPassword(keycloakId, "N3w-pass!");

      assertThatThrownBy(() -> userEmailService.resetPassword("reset-token", "N3w-pass!"))
        .isInstanceOf(UserException.class)
        .hasMessage(UserResponse.PASSWORD_RESET_FAILED.getMessage());
      assertThat(testUser.getPasswordHash()).isEqualTo("$2a$10$encodedPassword");
      assertThat(resetToken.isValid(LocalDateTime.now())).isTrue();
      verify(userRepository, never()).save(any());
    }

    @Test
    @DisplayName("Keycloak 은 바뀌었는데 DB 저장이 실패하면 재설정 링크를 다시 열어 다시 시도할 수 있다")
    void resetPassword_DbFailsAfterKeycloak_ReopensToken() {
      PasswordResetToken resetToken = validResetToken("reset-token");
      given(passwordResetTokenRepository.findByTokenWithUserForUpdate(Hashes.sha256Hex("reset-token"))).willReturn(Optional.of(resetToken));
      given(passwordEncoder.encode("N3w-pass!")).willReturn("encoded-new");
      given(userRepository.save(testUser)).willThrow(new org.springframework.dao.DataAccessResourceFailureException("db down"));

      assertThatThrownBy(() -> userEmailService.resetPassword("reset-token", "N3w-pass!"))
        .isInstanceOf(UserException.class)
        .hasMessage(UserResponse.PASSWORD_RESET_FAILED.getMessage());
      assertThat(resetToken.isValid(LocalDateTime.now())).isTrue();
    }

    @Test
    @DisplayName("Keycloak 을 부르기 전에 토큰을 잠가 사용함으로 저장한다(같은 링크로 동시에 와도 하나만 바꿈)")
    void resetPassword_MarksTokenUsedBeforeKeycloak() {
      PasswordResetToken resetToken = validResetToken("reset-token");
      given(passwordResetTokenRepository.findByTokenWithUserForUpdate(Hashes.sha256Hex("reset-token"))).willReturn(Optional.of(resetToken));
      given(passwordEncoder.encode("N3w-pass!")).willReturn("encoded-new");

      userEmailService.resetPassword("reset-token", "N3w-pass!");

      org.mockito.InOrder order = org.mockito.Mockito.inOrder(passwordResetTokenRepository, keycloakService);
      order.verify(passwordResetTokenRepository).save(resetToken);
      order.verify(keycloakService).resetPassword(keycloakId, "N3w-pass!");
    }
  }

  @Nested
  @DisplayName("인증 · 재설정 토큰 저장")
  class TokenStorageTests {

    private final Logger serviceLogger = (Logger) LoggerFactory.getLogger(UserEmailServiceImpl.class);
    private final ListAppender<ILoggingEvent> logs = new ListAppender<>();

    @BeforeEach
    void attachLogs() {
      logs.start();
      serviceLogger.addAppender(logs);
    }

    @AfterEach
    void detachLogs() {
      serviceLogger.detachAppender(logs);
    }

    @Test
    @DisplayName("인증 메일에는 토큰 원문을 보내고 저장 칸에는 그 SHA-256 만 남긴다")
    void verificationToken_StoresDigestOnly() {
      given(rateLimitService.tryAcquire(RateLimitService.Mail.VERIFICATION, testEmail)).willReturn(true);
      ReflectionTestUtils.setField(testUser, "emailVerified", false);
      given(userRepository.findByEmailIgnoreCase(testEmail)).willReturn(Optional.of(testUser));
      ArgumentCaptor<EmailToken> saved = ArgumentCaptor.forClass(EmailToken.class);
      ArgumentCaptor<String> mailed = ArgumentCaptor.forClass(String.class);

      userEmailService.resendVerificationEmail(testEmail);

      verify(emailTokenRepository).save(saved.capture());
      verify(mailService).sendVerificationEmail(eq(testEmail), mailed.capture());
      assertThat(saved.getValue().getToken())
        .isEqualTo(Hashes.sha256Hex(mailed.getValue()))
        .isNotEqualTo(mailed.getValue());
    }

    @Test
    @DisplayName("재설정 메일에는 토큰 원문을 보내고 저장 칸에는 그 SHA-256 만 남긴다")
    void resetToken_StoresDigestOnly() {
      ReflectionTestUtils.setField(testUser, "emailVerified", true);
      given(rateLimitService.tryAcquire(RateLimitService.Mail.PASSWORD_RESET, testEmail)).willReturn(true);
      given(userRepository.findByEmailIgnoreCase(testEmail)).willReturn(Optional.of(testUser));
      ArgumentCaptor<PasswordResetToken> saved = ArgumentCaptor.forClass(PasswordResetToken.class);
      ArgumentCaptor<String> mailed = ArgumentCaptor.forClass(String.class);

      userEmailService.requestPasswordReset(testEmail);

      verify(passwordResetTokenRepository).save(saved.capture());
      verify(mailService).sendPasswordResetEmail(eq(testEmail), mailed.capture());
      assertThat(saved.getValue().getToken())
        .isEqualTo(Hashes.sha256Hex(mailed.getValue()))
        .isNotEqualTo(mailed.getValue());
    }

    @Test
    @DisplayName("없거나 만료된 토큰을 거절할 때 로그에 토큰 원문을 남기지 않는다")
    void rejectedTokens_NotLogged() {
      String secret = "secret-token-7c1d";
      given(emailTokenRepository.findByTokenWithUser(Hashes.sha256Hex(secret))).willReturn(Optional.empty());
      given(passwordResetTokenRepository.findByTokenWithUserForUpdate(Hashes.sha256Hex(secret))).willReturn(Optional.empty());

      assertThatThrownBy(() -> userEmailService.verifyEmail(secret)).isInstanceOf(UserException.class);
      assertThatThrownBy(() -> userEmailService.resetPassword(secret, "newPassword1!")).isInstanceOf(UserException.class);

      assertThat(logs.list).isNotEmpty();
      assertThat(logs.list).extracting(ILoggingEvent::getFormattedMessage).noneMatch(m -> m.contains(secret));
    }
  }
}
