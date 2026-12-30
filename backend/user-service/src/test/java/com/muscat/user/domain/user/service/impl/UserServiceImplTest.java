package com.muscat.user.domain.user.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willDoNothing;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import com.muscat.commonlib.util.Hashes;
import com.muscat.user.common.enums.response.KeycloakResponse;
import com.muscat.user.common.enums.response.UserResponse;
import com.muscat.user.common.enums.type.AuthType;
import com.muscat.user.common.enums.type.UserRole;
import com.muscat.user.common.exception.KeycloakException;
import com.muscat.user.common.exception.UserException;
import com.muscat.user.domain.account.entity.Account;
import com.muscat.user.domain.account.repository.AccountRepository;
import com.muscat.user.domain.user.dto.request.UpdateProfileRequestDto;
import com.muscat.user.domain.user.entity.PasswordResetToken;
import com.muscat.user.domain.user.entity.User;
import com.muscat.user.domain.user.repository.EmailTokenRepository;
import com.muscat.user.domain.user.repository.UserRepository;
import com.muscat.user.domain.user.service.KeycloakService;
import com.muscat.user.domain.user.service.support.RevokedSubjects;
import com.muscat.user.domain.user.service.support.UserDeletionCleaner;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;

@ExtendWith(MockitoExtension.class)
@DisplayName("UserService 단위 테스트")
class UserServiceImplTest {

  @Mock
  private UserRepository userRepository;

  @Mock
  private EmailTokenRepository emailTokenRepository;

  @Mock
  private com.muscat.user.domain.user.repository.PasswordResetTokenRepository passwordResetTokenRepository;

  @Mock
  private AccountRepository accountRepository;

  @Mock
  private KeycloakService keycloakService;

  @Mock
  private PasswordEncoder passwordEncoder;

  @Mock
  private UserDeletionCleaner userDeletionCleaner;

  @Mock
  private RevokedSubjects revokedSubjects;

  @org.mockito.Spy
  private org.springframework.transaction.support.TransactionTemplate transactionTemplate =
    new org.springframework.transaction.support.TransactionTemplate(
      org.mockito.Mockito.mock(org.springframework.transaction.PlatformTransactionManager.class));

  @Mock
  private com.muscat.user.domain.user.service.UserEmailService userEmailService;

  @Mock
  private com.muscat.user.domain.account.service.AccountService accountService;

  @Spy
  private Clock clock = Clock.systemDefaultZone();

  @InjectMocks
  private UserServiceImpl userService;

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

  }

  @Nested
  @DisplayName("사용자 등록 테스트")
  class RegisterUserTests {

    @Test
    @DisplayName("가입 이메일은 앞뒤 공백을 빼고 소문자로 맞춰 Keycloak 과 DB 에 넣는다")
    void registerUser_LowercasesEmail() {
      given(userRepository.existsByEmailIgnoreCase("foo@example.com")).willReturn(false);
      given(keycloakService.createUser("foo@example.com", "password123")).willReturn(keycloakId);
      given(passwordEncoder.encode("password123")).willReturn("$2a$10$encoded");
      given(userRepository.save(any(User.class))).willAnswer(invocation -> invocation.getArgument(0));

      User result = userService.registerUser(" Foo@Example.COM ", "password123", testNickname);

      assertThat(result.getEmail()).isEqualTo("foo@example.com");
      verify(userRepository).existsByEmailIgnoreCase("foo@example.com");
      verify(keycloakService).createUser("foo@example.com", "password123");
    }

    @Test
    @DisplayName("정상적으로 사용자가 등록된다")
    void registerUser_Success() {
      // given
      String rawPassword = "password123";
      String encodedPassword = "$2a$10$encodedPassword";

      given(userRepository.existsByEmailIgnoreCase(testEmail)).willReturn(false);
      given(keycloakService.createUser(testEmail, rawPassword)).willReturn(keycloakId);
      given(passwordEncoder.encode(rawPassword)).willReturn(encodedPassword);
      given(userRepository.save(any(User.class))).willReturn(testUser);

      // when
      User result = userService.registerUser(testEmail, rawPassword, testNickname);

      // then
      assertThat(result).isNotNull();
      assertThat(result.getEmail()).isEqualTo(testEmail);
      assertThat(result.getNickname()).isEqualTo(testNickname);

      verify(userRepository).existsByEmailIgnoreCase(testEmail);
      verify(keycloakService).createUser(testEmail, rawPassword);
      verify(userRepository).save(any(User.class));
      verify(userEmailService).issueVerificationToken(testUser);
      // 가입하면 바로 주문할 수 있게 기본 계좌(가상 원화)를 같이 만듦
      verify(accountService).createDefaultAccount(testUser);
    }

    @Test
    @DisplayName("이미 존재하는 이메일이면 예외가 발생한다")
    void registerUser_EmailAlreadyExists_ThrowsException() {
      // given
      given(userRepository.existsByEmailIgnoreCase(testEmail)).willReturn(true);

      // when & then
      assertThatThrownBy(() ->
        userService.registerUser(testEmail, testPassword, testNickname)
      ).isInstanceOf(UserException.class)
        .hasMessage(UserResponse.EMAIL_ALREADY_EXISTS.getMessage());

      verify(keycloakService, never()).createUser(anyString(), anyString());
      verify(userRepository, never()).save(any(User.class));
    }

    @Test
    @DisplayName("Keycloak 사용자 생성 실패 시 예외가 발생한다")
    void registerUser_KeycloakFailure_ThrowsException() {
      // given
      given(userRepository.existsByEmailIgnoreCase(testEmail)).willReturn(false);
      given(keycloakService.createUser(testEmail, testPassword))
        .willThrow(new KeycloakException(KeycloakResponse.USER_CREATE_FAILED));

      // when & then
      assertThatThrownBy(() ->
        userService.registerUser(testEmail, testPassword, testNickname)
      ).isInstanceOf(KeycloakException.class);

      verify(userRepository, never()).save(any(User.class));
    }

    @Test
    @DisplayName("Keycloak 에 이미 있는 이메일(409)은 연결하지 않고 이미 가입된 이메일로 막는다")
    void registerUser_KeycloakConflict_EmailAlreadyExists() {
      // given
      given(userRepository.existsByEmailIgnoreCase(testEmail)).willReturn(false);
      given(keycloakService.createUser(testEmail, testPassword)).willThrow(
        new KeycloakException(KeycloakResponse.USER_ALREADY_EXISTS));

      // when & then
      assertThatThrownBy(() -> userService.registerUser(testEmail, testPassword, testNickname))
        .isInstanceOf(UserException.class)
        .hasMessage(UserResponse.EMAIL_ALREADY_EXISTS.getMessage());
      verify(userRepository, never()).save(any(User.class));
    }

    @Test
    @DisplayName("가입이 중간에 끊겨 Keycloak 에만 남은 계정은 지우고 다시 만든다")
    void registerUser_AbandonedKeycloakUser_Recreated() {
      given(keycloakService.createUser(testEmail, testPassword))
        .willThrow(new KeycloakException(KeycloakResponse.USER_ALREADY_EXISTS)).willReturn(keycloakId);
      given(keycloakService.findAbandonedUserId(testEmail)).willReturn("kc-left");
      given(userRepository.save(any(User.class))).willReturn(testUser);

      assertThat(userService.registerUser(testEmail, testPassword, testNickname)).isSameAs(testUser);

      InOrder order = inOrder(keycloakService);
      order.verify(keycloakService).deleteUser("kc-left");
      order.verify(keycloakService).createUser(testEmail, testPassword);
    }

    @Test
    @DisplayName("남은 Keycloak 계정을 DB 의 다른 사용자가 쓰면 지우지 않고 이미 가입된 이메일로 막는다")
    void registerUser_KeycloakUserLinkedInDb_Rejected() {
      given(keycloakService.createUser(testEmail, testPassword))
        .willThrow(new KeycloakException(KeycloakResponse.USER_ALREADY_EXISTS));
      given(keycloakService.findAbandonedUserId(testEmail)).willReturn("kc-left");
      given(userRepository.findByKeycloakId("kc-left")).willReturn(Optional.of(testUser));

      assertThatThrownBy(() -> userService.registerUser(testEmail, testPassword, testNickname))
        .isInstanceOf(UserException.class)
        .hasMessage(UserResponse.EMAIL_ALREADY_EXISTS.getMessage());
      verify(keycloakService, never()).deleteUser(anyString());
    }

    @Test
    @DisplayName("다른 사용자가 쓰는 닉네임이면 Keycloak 계정을 만들기 전에 막는다")
    void registerUser_NicknameTaken_Rejected() {
      // given
      given(userRepository.existsByEmailIgnoreCase(testEmail)).willReturn(false);
      given(userRepository.existsByNickname(testNickname)).willReturn(true);

      // when & then
      assertThatThrownBy(() -> userService.registerUser(testEmail, testPassword, testNickname))
        .isInstanceOf(UserException.class)
        .hasMessage(UserResponse.NICKNAME_ALREADY_EXISTS.getMessage());
      verify(keycloakService, never()).createUser(anyString(), anyString());
    }

    @Test
    @DisplayName("닉네임 확인을 지나 동시에 가입돼 유일 제약에 걸리면 Keycloak 계정을 지우고 닉네임 중복으로 답한다")
    void registerUser_NicknameRace_Duplicate() {
      given(userRepository.existsByEmailIgnoreCase(testEmail)).willReturn(false);
      given(keycloakService.createUser(testEmail, testPassword)).willReturn(keycloakId);
      given(passwordEncoder.encode(testPassword)).willReturn("encoded");
      given(userRepository.save(any(User.class))).willThrow(uniqueViolation("uk_users_nickname"));

      assertThatThrownBy(() -> userService.registerUser(testEmail, testPassword, testNickname))
        .isInstanceOf(UserException.class)
        .hasMessage(UserResponse.NICKNAME_ALREADY_EXISTS.getMessage());
      verify(keycloakService).deleteUser(keycloakId);
    }

    @Test
    @DisplayName("DB 저장이 실패하면 먼저 만든 Keycloak 계정을 지운다")
    void registerUser_LocalSaveFailure_DeletesKeycloakUser() {
      // given
      given(userRepository.existsByEmailIgnoreCase(testEmail)).willReturn(false);
      given(keycloakService.createUser(testEmail, testPassword)).willReturn(keycloakId);
      given(passwordEncoder.encode(testPassword)).willReturn("$2a$10$encodedPassword");
      given(userRepository.save(any(User.class)))
        .willThrow(new org.springframework.dao.DataAccessResourceFailureException("DB 연결 실패"));

      // when & then
      assertThatThrownBy(() -> userService.registerUser(testEmail, testPassword, testNickname))
        .isInstanceOf(UserException.class)
        .hasMessage(UserResponse.INTERNAL_SERVER_ERROR.getMessage());
      verify(keycloakService).deleteUser(keycloakId);
    }

    @Test
    @DisplayName("Keycloak 계정 지우기까지 실패해도 처음 오류로 응답한다")
    void registerUser_LocalSaveAndCleanupFailure_KeepsOriginalError() {
      // given
      given(userRepository.existsByEmailIgnoreCase(testEmail)).willReturn(false);
      given(keycloakService.createUser(testEmail, testPassword)).willReturn(keycloakId);
      given(passwordEncoder.encode(testPassword)).willReturn("$2a$10$encodedPassword");
      given(userRepository.save(any(User.class)))
        .willThrow(new org.springframework.dao.DataAccessResourceFailureException("DB 연결 실패"));
      willThrow(new KeycloakException(KeycloakResponse.USER_DELETE_FAILED))
        .given(keycloakService).deleteUser(keycloakId);

      // when & then
      assertThatThrownBy(() -> userService.registerUser(testEmail, testPassword, testNickname))
        .isInstanceOf(UserException.class)
        .hasMessage(UserResponse.INTERNAL_SERVER_ERROR.getMessage());
    }
  }

  @Nested
  @DisplayName("내 프로필 찾기 · 만들기")
  class GetOrCreateProfileTests {

    private static final String NEW_EMAIL = "new@example.com";

    @Test
    @DisplayName("Keycloak ID 로 찾은 사용자를 돌려주고, email 이 같으면 저장하지 않는다")
    void getOrCreateProfile_Existing_ReturnsUser() {
      given(userRepository.findByKeycloakId(keycloakId)).willReturn(Optional.of(testUser));

      User result = userService.getOrCreateProfile(keycloakId, testEmail, testNickname, true);

      assertThat(result).isSameAs(testUser);
      verify(userRepository, never()).save(any());
    }

    @Test
    @DisplayName("미인증 사용자가 인증된 토큰으로 오면 가입 비밀번호와 세션을 지운 뒤 인증된 사용자로 바꾼다")
    void getOrCreateProfile_LinkedUnverifiedUser_VerifiedWithoutPassword() {
      User unverified = unverifiedUser();
      given(userRepository.findByKeycloakId(keycloakId)).willReturn(Optional.of(unverified));
      given(userRepository.findByIdWithLock(3L)).willReturn(Optional.of(unverified));
      given(userRepository.save(unverified)).willReturn(unverified);

      User result = userService.getOrCreateProfile(keycloakId, testEmail, testNickname, true);

      assertThat(result.isEmailVerified()).isTrue();
      assertThat(result.getPasswordHash()).isNull();
      InOrder order = inOrder(keycloakService, userRepository);
      order.verify(keycloakService).removePassword(keycloakId);
      order.verify(keycloakService).logoutUserSessions(keycloakId);
      order.verify(userRepository).save(unverified);
    }

    @Test
    @DisplayName("가입 비밀번호를 못 지우면 미인증으로 두고 프로필은 돌려준다")
    void getOrCreateProfile_PasswordRemovalFails_StaysUnverified() {
      User unverified = unverifiedUser();
      given(userRepository.findByKeycloakId(keycloakId)).willReturn(Optional.of(unverified));
      willThrow(new KeycloakException(KeycloakResponse.API_ERROR)).given(keycloakService).removePassword(keycloakId);

      User result = userService.getOrCreateProfile(keycloakId, testEmail, testNickname, true);

      assertThat(result.isEmailVerified()).isFalse();
      assertThat(result.getPasswordHash()).isEqualTo("signup-hash");
      verify(userRepository, never()).save(any());
    }

    @Test
    @DisplayName("미인증 토큰이면 미인증 사용자를 그대로 둔다")
    void getOrCreateProfile_UnverifiedToken_NotVerified() {
      given(userRepository.findByKeycloakId(keycloakId)).willReturn(Optional.of(unverifiedUser()));

      assertThat(userService.getOrCreateProfile(keycloakId, testEmail, testNickname, false).isEmailVerified()).isFalse();
      verify(keycloakService, never()).removePassword(any());
    }

    private User unverifiedUser() {
      return User.builder().id(3L).keycloakId(keycloakId).email(testEmail).nickname(testNickname)
        .passwordHash("signup-hash").build();
    }

    @Test
    @DisplayName("Keycloak ID 로 없으면 토큰 정보로 만든다")
    void getOrCreateProfile_Missing_CreatesFromToken() {
      User created = User.builder().id(2L).keycloakId(keycloakId).email(testEmail).nickname(testNickname).build();
      given(userRepository.findByKeycloakId(keycloakId)).willReturn(Optional.empty());
      given(userRepository.existsByEmailIgnoreCase(testEmail)).willReturn(false);
      given(userRepository.save(any(User.class))).willAnswer(invocation -> invocation.getArgument(0));

      User result = userService.getOrCreateProfile(keycloakId, testEmail, testNickname, true);

      assertThat(result.getKeycloakId()).isEqualTo(keycloakId);
      assertThat(result.getEmail()).isEqualTo(testEmail);
      assertThat(result.getNickname()).isEqualTo(testNickname);
      assertThat(result.isEmailVerified()).isTrue();
      assertThat(result.getLastLoginAt()).isNotNull();
      verify(userRepository).save(any(User.class));
    }

    @ParameterizedTest(name = "이메일 확인 때 이미 있음: {0}")
    @ValueSource(booleans = {false, true})
    @DisplayName("같은 사용자의 다른 요청이 먼저 만들었으면 그 프로필을 돌려준다")
    void getOrCreateProfile_CreatedByConcurrentRequest(boolean emailFound) {
      given(userRepository.findByKeycloakId(keycloakId)).willReturn(Optional.empty(), Optional.of(testUser));
      given(userRepository.existsByEmailIgnoreCase(testEmail)).willReturn(emailFound);
      lenient().when(userRepository.save(any(User.class))).thenThrow(new DataIntegrityViolationException("duplicate key"));

      assertThat(userService.getOrCreateProfile(keycloakId, testEmail, testNickname, true)).isSameAs(testUser);
    }

    @Test
    @DisplayName("만들다 난 제약 위반이 같은 사용자 때문이 아니면 그 예외가 그대로 난다")
    void getOrCreateProfile_OtherViolation_Thrown() {
      DataIntegrityViolationException failure = new DataIntegrityViolationException("other");
      given(userRepository.findByKeycloakId(keycloakId)).willReturn(Optional.empty());
      given(userRepository.save(any(User.class))).willThrow(failure);

      assertThatThrownBy(() -> userService.getOrCreateProfile(keycloakId, testEmail, testNickname, true)).isSameAs(failure);
    }

    @Test
    @DisplayName("탈퇴 기록이 남은 Keycloak ID 는 남은 토큰으로 불러도 다시 만들지 않고 USER_NOT_FOUND 다")
    void getOrCreateProfile_DeletedUser_NotRecreated() {
      given(userRepository.findByKeycloakId(keycloakId)).willReturn(Optional.empty());
      given(userDeletionCleaner.wasDeleted(keycloakId)).willReturn(true);

      assertThatThrownBy(() -> userService.getOrCreateProfile(keycloakId, testEmail, testNickname, true))
        .isInstanceOf(UserException.class)
        .hasMessage(UserResponse.USER_NOT_FOUND.getMessage());
      verify(userRepository, never()).save(any());
    }

    @Test
    @DisplayName("email_verified 클레임이 거짓이면 미인증으로 만든다")
    void getOrCreateProfile_UnverifiedEmailClaim_CreatesUnverified() {
      User created = User.builder().id(2L).keycloakId(keycloakId).email(testEmail).nickname(testNickname).build();
      given(userRepository.findByKeycloakId(keycloakId)).willReturn(Optional.empty());
      given(userRepository.existsByEmailIgnoreCase(testEmail)).willReturn(false);
      given(userRepository.save(any(User.class))).willAnswer(invocation -> invocation.getArgument(0));

      User result = userService.getOrCreateProfile(keycloakId, testEmail, testNickname, false);

      assertThat(result.isEmailVerified()).isFalse();
    }

    @Test
    @DisplayName("구글 이름은 띄어쓰기 · 기호를 빼고 20자까지 닉네임으로 쓴다")
    void getOrCreateProfile_GoogleName_CleanedToRule() {
      User created = User.builder().id(2L).keycloakId(keycloakId).email(testEmail).nickname("HongGildong").build();
      given(userRepository.findByKeycloakId(keycloakId)).willReturn(Optional.empty());
      given(userRepository.existsByEmailIgnoreCase(testEmail)).willReturn(false);
      given(userRepository.save(any(User.class))).willAnswer(invocation -> invocation.getArgument(0));

      userService.getOrCreateProfile(keycloakId, testEmail, "Hong Gildong!", true);

      verify(userRepository).save(argThat(user -> "HongGildong".equals(user.getNickname())));
    }

    @Test
    @DisplayName("구글 이름이 다른 사용자의 닉네임이면 닉네임을 비워 두고 만든다")
    void getOrCreateProfile_GoogleNameTaken_LeavesNicknameEmpty() {
      User created = User.builder().id(2L).keycloakId(keycloakId).email(testEmail).build();
      given(userRepository.findByKeycloakId(keycloakId)).willReturn(Optional.empty());
      given(userRepository.existsByEmailIgnoreCase(testEmail)).willReturn(false);
      given(userRepository.existsByNickname("홍길동")).willReturn(true);
      given(userRepository.save(any(User.class))).willAnswer(invocation -> invocation.getArgument(0));

      User result = userService.getOrCreateProfile(keycloakId, testEmail, "홍길동", true);

      assertThat(result.getNickname()).isNull();
      verify(userRepository).save(argThat(user -> user.getNickname() == null));
    }

    @Test
    @DisplayName("구글 이름을 다듬어 2자가 안 되면 닉네임을 비워 두고 만든다")
    void getOrCreateProfile_GoogleNameTooShort_LeavesNicknameEmpty() {
      User created = User.builder().id(2L).keycloakId(keycloakId).email(testEmail).build();
      given(userRepository.findByKeycloakId(keycloakId)).willReturn(Optional.empty());
      given(userRepository.existsByEmailIgnoreCase(testEmail)).willReturn(false);
      given(userRepository.save(any(User.class))).willAnswer(invocation -> invocation.getArgument(0));

      userService.getOrCreateProfile(keycloakId, testEmail, "J!", true);

      verify(userRepository).save(argThat(user -> user.getNickname() == null));
    }

    @Test
    @DisplayName("Keycloak 에서 email 이 바뀌었으면 새 행을 만들지 않고 DB email 을 토큰 값으로 바꾼다")
    void getOrCreateProfile_EmailChanged_UpdatesEmail() {
      given(userRepository.findByKeycloakId(keycloakId)).willReturn(Optional.of(testUser));
      given(userRepository.existsByEmailIgnoreCase(NEW_EMAIL)).willReturn(false);
      given(userRepository.save(testUser)).willReturn(testUser);

      User result = userService.getOrCreateProfile(keycloakId, NEW_EMAIL, testNickname, true);

      assertThat(result.getEmail()).isEqualTo(NEW_EMAIL);
      verify(userRepository).save(testUser);
      verify(userRepository, times(1)).save(any(User.class));
    }

    @Test
    @DisplayName("토큰 email 을 다른 사용자가 쓰고 있으면 바꾸지 않고 그대로 돌려준다")
    void getOrCreateProfile_EmailTakenByOther_KeepsEmail() {
      given(userRepository.findByKeycloakId(keycloakId)).willReturn(Optional.of(testUser));
      given(userRepository.existsByEmailIgnoreCase(NEW_EMAIL)).willReturn(true);

      User result = userService.getOrCreateProfile(keycloakId, NEW_EMAIL, testNickname, true);

      assertThat(result.getEmail()).isEqualTo(testEmail);
      verify(userRepository, never()).save(any());
    }

    @Test
    @DisplayName("대소문자만 다르면 같은 email 로 보고 바꾸지 않는다")
    void getOrCreateProfile_CaseOnlyDifference_KeepsEmail() {
      testUser.changeEmail("Test@Example.com");
      given(userRepository.findByKeycloakId(keycloakId)).willReturn(Optional.of(testUser));

      User result = userService.getOrCreateProfile(keycloakId, "test@example.com", testNickname, true);

      assertThat(result.getEmail()).isEqualTo("Test@Example.com");
      verify(userRepository, never()).existsByEmailIgnoreCase(anyString());
      verify(userRepository, never()).save(any());
    }

    @Test
    @DisplayName("토큰에 email 이 없으면 찾은 사용자를 그대로 돌려준다")
    void getOrCreateProfile_NoEmailClaim_ReturnsExisting() {
      given(userRepository.findByKeycloakId(keycloakId)).willReturn(Optional.of(testUser));

      User result = userService.getOrCreateProfile(keycloakId, null, null, true);

      assertThat(result).isSameAs(testUser);
      verify(userRepository, never()).existsByEmailIgnoreCase(anyString());
      verify(userRepository, never()).save(any());
    }

    @Test
    @DisplayName("Keycloak ID 로 없고 토큰에 email 도 없으면 사용자 없음이다")
    void getOrCreateProfile_MissingWithoutEmail_NotFound() {
      given(userRepository.findByKeycloakId(keycloakId)).willReturn(Optional.empty());

      assertThatThrownBy(() -> userService.getOrCreateProfile(keycloakId, null, null, true))
        .isInstanceOf(UserException.class)
        .hasMessage(UserResponse.USER_NOT_FOUND.getMessage());
      verify(userRepository, never()).save(any());
    }

    @Test
    @DisplayName("Keycloak ID 로 없고 그 email 을 다른 사용자가 쓰면 잇지 않고 중복으로 막는다")
    void getOrCreateProfile_MissingEmailTakenByOther_Conflict() {
      given(userRepository.findByKeycloakId(keycloakId)).willReturn(Optional.empty());
      given(userRepository.existsByEmailIgnoreCase(testEmail)).willReturn(true);

      assertThatThrownBy(() -> userService.getOrCreateProfile(keycloakId, testEmail, testNickname, true))
        .isInstanceOf(UserException.class)
        .hasMessage(UserResponse.EMAIL_ALREADY_EXISTS.getMessage());
      verify(userRepository, never()).save(any());
    }
  }

  @Nested
  @DisplayName("계정 삭제 테스트")
  class DeleteAccountTests {

    @Test
    @DisplayName("정상적으로 계정이 삭제된다")
    void deleteAccount_Success() {
      // given
      ReflectionTestUtils.setField(testUser, "passwordHash", "$2a$10$encodedPassword");
      ReflectionTestUtils.setField(testUser, "accounts", new ArrayList<>());

      given(userRepository.findByKeycloakIdWithAccounts(keycloakId)).willReturn(Optional.of(testUser));
      given(passwordEncoder.matches(testPassword, testUser.getPasswordHash())).willReturn(true);
      given(accountRepository.findByUserIdWithLock(testUser.getId())).willReturn(new ArrayList<>());
      // when
      userService.deleteAccount(keycloakId, testPassword, null);

      // then
      verify(emailTokenRepository).deleteByUser(testUser);
      verify(userRepository).delete(testUser);
      verify(userDeletionCleaner).record(keycloakId);
      verify(userDeletionCleaner).cleanUp(keycloakId);
      verify(revokedSubjects).revoke(keycloakId);
      verify(keycloakService, never()).deleteUser(any());
    }

    @Test
    @DisplayName("비밀번호가 일치하지 않으면 예외가 발생한다")
    void deleteAccount_InvalidPassword_ThrowsException() {
      // given
      String wrongPassword = "wrongPassword";
      ReflectionTestUtils.setField(testUser, "passwordHash", "$2a$10$encodedPassword");

      given(userRepository.findByKeycloakIdWithAccounts(keycloakId)).willReturn(Optional.of(testUser));
      given(passwordEncoder.matches(wrongPassword, testUser.getPasswordHash())).willReturn(false);

      // when & then
      assertThatThrownBy(() ->
        userService.deleteAccount(keycloakId, wrongPassword, null)
      ).isInstanceOf(UserException.class)
        .hasMessage(UserResponse.INVALID_PASSWORD.getMessage());

      verify(userRepository, never()).delete(any(User.class));
    }

    @Test
    @DisplayName("잔액이 있어도 계좌를 모두 지운다")
    void deleteAccount_WithBalance_DeletesAllAccounts() {
      Account first = Account.builder().id(1L).user(testUser).balanceKrw(new BigDecimal("1000000")).balanceUsd(BigDecimal.ZERO).build();
      Account second = Account.builder().id(2L).user(testUser).balanceKrw(BigDecimal.ZERO).balanceUsd(new BigDecimal("12.5")).build();
      given(userRepository.findByKeycloakIdWithAccounts(keycloakId)).willReturn(Optional.of(testUser));
      given(passwordEncoder.matches(testPassword, testUser.getPasswordHash())).willReturn(true);
      given(accountRepository.findByUserIdWithLock(testUser.getId())).willReturn(Arrays.asList(first, second));

      userService.deleteAccount(keycloakId, testPassword, null);

      verify(accountRepository).deleteAll(Arrays.asList(first, second));
      verify(passwordResetTokenRepository).deleteByUser(testUser);
      verify(userRepository).delete(testUser);
    }

    @Test
    @DisplayName("비밀번호가 있는 사용자가 비밀번호 없이 보내면 거절한다")
    void deleteAccount_PasswordUserWithoutPassword_Rejected() {
      given(userRepository.findByKeycloakIdWithAccounts(keycloakId)).willReturn(Optional.of(testUser));

      assertThatThrownBy(() -> userService.deleteAccount(keycloakId, null, Instant.now()))
        .isInstanceOf(UserException.class)
        .hasMessage(UserResponse.INVALID_PASSWORD.getMessage());
      verify(userRepository, never()).delete(any(User.class));
    }

    @Test
    @DisplayName("비밀번호 없는 사용자(구글)는 방금 로그인한 토큰이면 지운다")
    void deleteAccount_SocialUserRecentLogin_Deletes() {
      ReflectionTestUtils.setField(testUser, "passwordHash", null);
      given(userRepository.findByKeycloakIdWithAccounts(keycloakId)).willReturn(Optional.of(testUser));
      given(accountRepository.findByUserIdWithLock(testUser.getId())).willReturn(new ArrayList<>());

      userService.deleteAccount(keycloakId, null, Instant.now().minus(Duration.ofMinutes(1)));

      verify(userRepository).delete(testUser);
    }

    @Test
    @DisplayName("비밀번호 없는 사용자(구글)는 로그인한 지 오래됐거나 시각이 없으면 다시 로그인하라고 한다")
    void deleteAccount_SocialUserStaleLogin_RequiresReauth() {
      ReflectionTestUtils.setField(testUser, "passwordHash", null);
      given(userRepository.findByKeycloakIdWithAccounts(keycloakId)).willReturn(Optional.of(testUser));

      for (Instant authTime : Arrays.asList(Instant.now().minus(Duration.ofMinutes(6)), null)) {
        assertThatThrownBy(() -> userService.deleteAccount(keycloakId, null, authTime))
          .isInstanceOf(UserException.class)
          .hasMessage(UserResponse.REAUTH_REQUIRED.getMessage());
      }
      verify(userRepository, never()).delete(any(User.class));
    }

    @Test
    @DisplayName("탈퇴 기록은 DB 삭제와 같은 트랜잭션에서 남기고, 정리는 커밋 뒤에 한다")
    void deleteAccount_RecordsInTransactionAndCleansUpAfter() {
      ReflectionTestUtils.setField(testUser, "passwordHash", "$2a$10$encodedPassword");
      ReflectionTestUtils.setField(testUser, "accounts", new ArrayList<>());
      given(userRepository.findByKeycloakIdWithAccounts(keycloakId)).willReturn(Optional.of(testUser));
      given(passwordEncoder.matches(testPassword, testUser.getPasswordHash())).willReturn(true);
      given(accountRepository.findByUserIdWithLock(testUser.getId())).willReturn(new ArrayList<>());

      userService.deleteAccount(keycloakId, testPassword, null);

      org.mockito.InOrder order = org.mockito.Mockito.inOrder(userRepository, userDeletionCleaner);
      order.verify(userRepository).delete(testUser);
      order.verify(userDeletionCleaner).record(keycloakId);
      order.verify(userDeletionCleaner).cleanUp(keycloakId);
    }
  }

  @Nested
  @DisplayName("프로필 수정 테스트")
  class UpdateProfileTests {

    @Test
    @DisplayName("정상적으로 닉네임이 변경된다")
    void updateProfile_Success() {
      // given
      String newNickname = "NewNickname";
      UpdateProfileRequestDto request = new UpdateProfileRequestDto();
      request.setNickname(newNickname);

      given(userRepository.findByKeycloakId(keycloakId)).willReturn(Optional.of(testUser));
      given(userRepository.existsByNickname(newNickname)).willReturn(false);
      given(userRepository.save(testUser)).willReturn(testUser);

      // when
      User result = userService.updateProfile(keycloakId, request);

      // then
      assertThat(result.getNickname()).isEqualTo(newNickname);
      verify(userRepository).save(testUser);
    }

    @Test
    @DisplayName("닉네임 확인을 지나 동시에 저장돼 유일 제약에 걸려도 닉네임 중복으로 답한다")
    void updateProfile_NicknameRace_Duplicate() {
      UpdateProfileRequestDto request = new UpdateProfileRequestDto();
      request.setNickname("NewNick");
      given(userRepository.findByKeycloakId(keycloakId)).willReturn(Optional.of(testUser));
      given(userRepository.existsByNickname("NewNick")).willReturn(false);
      given(userRepository.save(any(User.class))).willAnswer(invocation -> invocation.getArgument(0));
      org.mockito.BDDMockito.willThrow(uniqueViolation("uk_users_nickname")).given(userRepository).flush();

      assertThatThrownBy(() -> userService.updateProfile(keycloakId, request))
        .isInstanceOf(UserException.class)
        .hasMessage(UserResponse.NICKNAME_ALREADY_EXISTS.getMessage());
    }

    @Test
    @DisplayName("중복된 닉네임이면 예외가 발생한다")
    void updateProfile_DuplicateNickname_ThrowsException() {
      // given
      String duplicateNickname = "ExistingNickname";
      UpdateProfileRequestDto request = new UpdateProfileRequestDto();
      request.setNickname(duplicateNickname);

      given(userRepository.findByKeycloakId(keycloakId)).willReturn(Optional.of(testUser));
      given(userRepository.existsByNickname(duplicateNickname)).willReturn(true);

      // when & then
      assertThatThrownBy(() ->
        userService.updateProfile(keycloakId, request)
      ).isInstanceOf(UserException.class)
        .hasMessage(UserResponse.NICKNAME_ALREADY_EXISTS.getMessage());

      verify(userRepository, never()).save(any(User.class));
    }

    @Test
    @DisplayName("동일한 닉네임으로 변경하는 것은 허용된다")
    void updateProfile_SameNickname_Success() {
      // given
      UpdateProfileRequestDto request = new UpdateProfileRequestDto();
      request.setNickname(testNickname); // Same as current

      given(userRepository.findByKeycloakId(keycloakId)).willReturn(Optional.of(testUser));
      given(userRepository.save(testUser)).willReturn(testUser);

      // when
      User result = userService.updateProfile(keycloakId, request);

      // then
      assertThat(result.getNickname()).isEqualTo(testNickname);
      verify(userRepository, never()).existsByNickname(anyString());
      verify(userRepository).save(testUser);
    }

    @Test
    @DisplayName("닉네임이 null이면 변경되지 않는다")
    void updateProfile_NullNickname_NoChange() {
      // given
      UpdateProfileRequestDto request = new UpdateProfileRequestDto();
      request.setNickname(null);

      given(userRepository.findByKeycloakId(keycloakId)).willReturn(Optional.of(testUser));

      // when
      User result = userService.updateProfile(keycloakId, request);

      // then
      assertThat(result.getNickname()).isEqualTo(testNickname);
      verify(userRepository, never()).existsByNickname(anyString());
      verify(userRepository, never()).save(any(User.class));
    }
  }

  @Nested
  @DisplayName("관리자 API 테스트")
  class AdminApiTests {

    @Test
    @DisplayName("관리자가 사용자 비밀번호를 변경한다")
    void adminUpdatePassword_Success() {
      // given
      Long userId = 1L;
      String newPassword = "newPassword123";

      given(userRepository.findById(userId)).willReturn(Optional.of(testUser));
      given(userRepository.save(testUser)).willReturn(testUser);
      given(passwordEncoder.encode(newPassword)).willReturn("$2a$10$encodedNewPassword");
      willDoNothing().given(keycloakService).resetPassword(keycloakId, newPassword);

      // when
      userService.adminUpdatePassword(userId, newPassword);

      // then
      assertThat(testUser.getPasswordHash()).isEqualTo("$2a$10$encodedNewPassword");
      InOrder order = inOrder(userRepository, keycloakService);
      order.verify(userRepository).save(testUser);
      order.verify(keycloakService).resetPassword(keycloakId, newPassword);
      order.verify(keycloakService).logoutUserSessions(keycloakId);
    }

    @Test
    @DisplayName("관리자가 사용자 닉네임을 변경한다")
    void adminUpdateNickname_Success() {
      // given
      Long userId = 1L;
      String newNickname = "AdminChanged";

      given(userRepository.findById(userId)).willReturn(Optional.of(testUser));
      given(userRepository.save(testUser)).willReturn(testUser);

      // when
      User result = userService.adminUpdateNickname(userId, newNickname);

      // then
      assertThat(result.getNickname()).isEqualTo(newNickname);
      verify(userRepository).save(testUser);
    }

    @Test
    @DisplayName("관리자도 다른 사용자가 쓰는 닉네임으로는 바꾸지 못한다")
    void adminUpdateNickname_TakenByOther_Rejected() {
      given(userRepository.findById(1L)).willReturn(Optional.of(testUser));
      given(userRepository.existsByNickname("Taken")).willReturn(true);

      assertThatThrownBy(() -> userService.adminUpdateNickname(1L, "Taken"))
        .isInstanceOf(UserException.class)
        .hasMessage(UserResponse.NICKNAME_ALREADY_EXISTS.getMessage());
      verify(userRepository, never()).save(any(User.class));
    }

    @Test
    @DisplayName("관리자가 지금 닉네임 그대로 저장하면 중복으로 보지 않는다")
    void adminUpdateNickname_SameNickname_Saves() {
      given(userRepository.findById(1L)).willReturn(Optional.of(testUser));
      given(userRepository.save(testUser)).willReturn(testUser);

      userService.adminUpdateNickname(1L, testNickname);

      verify(userRepository, never()).existsByNickname(anyString());
      verify(userRepository).save(testUser);
    }

    @Test
    @DisplayName("닉네임 확인을 지나 동시에 저장돼 유일 제약에 걸려도 닉네임 중복으로 답한다")
    void adminUpdateNickname_NicknameRace_Duplicate() {
      given(userRepository.findById(1L)).willReturn(Optional.of(testUser));
      given(userRepository.existsByNickname("NewNick")).willReturn(false);
      given(userRepository.save(testUser)).willReturn(testUser);
      willThrow(uniqueViolation("uk_users_nickname")).given(userRepository).flush();

      assertThatThrownBy(() -> userService.adminUpdateNickname(1L, "NewNick"))
        .isInstanceOf(UserException.class)
        .hasMessage(UserResponse.NICKNAME_ALREADY_EXISTS.getMessage());
    }

    @Test
    @DisplayName("닉네임이 아닌 유일 제약 위반은 그 예외가 그대로 난다")
    void adminUpdateNickname_OtherViolation_Propagates() {
      given(userRepository.findById(1L)).willReturn(Optional.of(testUser));
      given(userRepository.save(testUser)).willReturn(testUser);
      DataIntegrityViolationException failure = uniqueViolation("uk_users_email");
      willThrow(failure).given(userRepository).flush();

      assertThatThrownBy(() -> userService.adminUpdateNickname(1L, "NewNick")).isSameAs(failure);
    }

    @Test
    @DisplayName("관리자가 사용자를 강제 탈퇴시킨다")
    void adminDeleteUser_Success() {
      // given
      Long userId = 1L;

      given(userRepository.findById(userId)).willReturn(Optional.of(testUser));
      Account account = Account.builder().id(7L).user(testUser).balanceKrw(new BigDecimal("1000000")).balanceUsd(BigDecimal.ZERO).build();
      given(accountRepository.findByUserIdWithLock(userId)).willReturn(List.of(account));
      willDoNothing().given(emailTokenRepository).deleteByUser(testUser);
      willDoNothing().given(passwordResetTokenRepository).deleteByUser(testUser);
      willDoNothing().given(accountRepository).deleteAll(any());
      willDoNothing().given(userRepository).delete(testUser);

      // when
      userService.adminDeleteUser(userId, "kc-admin");

      // then
      verify(emailTokenRepository).deleteByUser(testUser);
      verify(passwordResetTokenRepository).deleteByUser(testUser);
      verify(accountRepository).findByUserIdWithLock(userId);
      verify(accountRepository).deleteAll(List.of(account));
      verify(userDeletionCleaner).record(keycloakId);
      verify(userDeletionCleaner).cleanUp(keycloakId);
      verify(keycloakService, never()).deleteUser(any());
      verify(userRepository).delete(testUser);
      verify(revokedSubjects).revoke(testUser.getKeycloakId());
    }

    @Test
    @DisplayName("관리자는 자기 계정을 강제 탈퇴시킬 수 없다")
    void adminDeleteUser_Self_Rejected() {
      given(userRepository.findById(1L)).willReturn(Optional.of(testUser));

      assertThatThrownBy(() -> userService.adminDeleteUser(1L, keycloakId))
        .isInstanceOf(UserException.class)
        .hasMessage(UserResponse.CANNOT_DISABLE_OWN_ACCOUNT.getMessage());
      verify(userRepository, never()).delete(any());
      verify(revokedSubjects, never()).revoke(any());
    }

    @Test
    @DisplayName("미인증 사용자를 탈퇴와 같은 길로 지운다")
    void deleteUnverified_RemovesLikeWithdrawal() {
      ReflectionTestUtils.setField(testUser, "emailVerified", false);
      given(userRepository.findByIdWithLock(1L)).willReturn(Optional.of(testUser));
      given(accountRepository.findByUserIdWithLock(1L)).willReturn(List.of());

      assertThat(userService.deleteUnverified(1L)).isTrue();

      verify(userRepository).delete(testUser);
      verify(userDeletionCleaner).record(keycloakId);
      verify(userDeletionCleaner).cleanUp(keycloakId);
    }

    @Test
    @DisplayName("그사이 인증한 사용자는 지우지 않는다")
    void deleteUnverified_SkipsVerified() {
      testUser.verifyEmail();
      given(userRepository.findByIdWithLock(1L)).willReturn(Optional.of(testUser));

      assertThat(userService.deleteUnverified(1L)).isFalse();

      verify(userRepository, never()).delete(any());
      verify(userDeletionCleaner, never()).cleanUp(any());
    }
  }

  @Nested
  @DisplayName("Keycloak 사용자 동기화 테스트")
  class CreateUserFromKeycloakTests {

    @Test
    @DisplayName("Keycloak OAuth 사용자를 생성한다")
    void createUserFromKeycloak_Success() {
      // given
      String keycloakId = "keycloak-123";
      String email = "oauth@example.com";
      String nickname = "oauthUser";

      User oauthUser = User.builder()
        .id(1L)
        .keycloakId(keycloakId)
        .email(email)
        .nickname(nickname)
        .build();

      given(userRepository.existsByEmailIgnoreCase(email)).willReturn(false);
      given(userRepository.save(any(User.class))).willReturn(oauthUser);

      // when
      User result = userService.createUserFromKeycloak(keycloakId, email, nickname, true);

      // then
      assertThat(result).isNotNull();
      assertThat(result.getEmail()).isEqualTo(email);
      assertThat(result.getKeycloakId()).isEqualTo(keycloakId);
      verify(userRepository).save(any(User.class));
      verify(accountService).createDefaultAccount(oauthUser);
    }

    @Test
    @DisplayName("이미 존재하는 이메일이면 예외가 발생한다")
    void createUserFromKeycloak_DuplicateEmail_ThrowsException() {
      // given
      String email = "existing@example.com";
      given(userRepository.existsByEmailIgnoreCase(email)).willReturn(true);

      // when & then
      assertThatThrownBy(() ->
        userService.createUserFromKeycloak("keycloak-123", email, "nickname", true))
        .isInstanceOf(UserException.class)
        .hasMessage(UserResponse.EMAIL_ALREADY_EXISTS.getMessage());
    }
  }

  @Nested
  @DisplayName("비밀번호 변경 테스트")
  class ChangePasswordTests {

    @Test
    @DisplayName("Keycloak 을 부르는 사이 바뀐 다른 칸은 지키고 비밀번호만 바꾼다")
    void changePassword_KeepsConcurrentChange() {
      User current = User.builder().id(1L).email(testEmail).nickname("새닉네임").keycloakId(keycloakId)
        .passwordHash("$2a$10$encodedPassword").enabled(false).build();
      given(userRepository.findByKeycloakId(keycloakId)).willReturn(Optional.of(testUser));
      given(userRepository.findByIdWithLock(1L)).willReturn(Optional.of(current));
      given(passwordEncoder.matches(testPassword, "$2a$10$encodedPassword")).willReturn(true);
      given(passwordEncoder.encode("newPassw0rd!")).willReturn("$2a$10$encodedNewPassword");

      userService.changePassword(keycloakId, testPassword, "newPassw0rd!");

      verify(userRepository).save(current);
      verify(userRepository, never()).save(testUser);
      assertThat(current.getPasswordHash()).isEqualTo("$2a$10$encodedNewPassword");
      assertThat(current.getNickname()).isEqualTo("새닉네임");
      assertThat(current.isEnabled()).isFalse();
    }

    @Test
    @DisplayName("현재 비밀번호가 맞으면 Keycloak 과 DB 해시를 같이 바꾼다")
    void changePassword_UpdatesKeycloakAndLocalHash() {
      given(userRepository.findByKeycloakId(keycloakId)).willReturn(Optional.of(testUser));
      given(passwordEncoder.matches(testPassword, "$2a$10$encodedPassword")).willReturn(true);
      given(passwordEncoder.encode("newPassw0rd!")).willReturn("$2a$10$encodedNewPassword");

      userService.changePassword(keycloakId, testPassword, "newPassw0rd!");

      verify(keycloakService).resetPassword(keycloakId, "newPassw0rd!");
      assertThat(testUser.getPasswordHash()).isEqualTo("$2a$10$encodedNewPassword");
      verify(userRepository).save(testUser);
      verify(keycloakService).logoutUserSessions(keycloakId);
    }

    @Test
    @DisplayName("DB 해시 저장이 실패하면 Keycloak 비밀번호를 현재 비밀번호로 되돌리고 실패로 끝낸다")
    void changePassword_LocalSaveFails_RevertsKeycloak() {
      given(userRepository.findByKeycloakId(keycloakId)).willReturn(Optional.of(testUser));
      given(passwordEncoder.matches(testPassword, "$2a$10$encodedPassword")).willReturn(true);
      given(passwordEncoder.encode("newPassw0rd!")).willReturn("$2a$10$encodedNewPassword");
      given(userRepository.save(testUser)).willThrow(new QueryTimeoutException("db"));

      assertThatThrownBy(() -> userService.changePassword(keycloakId, testPassword, "newPassw0rd!"))
        .isInstanceOf(UserException.class)
        .hasMessage(UserResponse.PASSWORD_CHANGE_FAILED.getMessage());

      InOrder order = inOrder(keycloakService);
      order.verify(keycloakService).resetPassword(keycloakId, "newPassw0rd!");
      order.verify(keycloakService).resetPassword(keycloakId, testPassword);
      verify(keycloakService, never()).logoutUserSessions(any());
    }

    @Test
    @DisplayName("세션 종료가 실패해도 바뀐 비밀번호는 그대로 둔다")
    void changePassword_LogoutFails_KeepsNewPassword() {
      given(userRepository.findByKeycloakId(keycloakId)).willReturn(Optional.of(testUser));
      given(passwordEncoder.matches(testPassword, "$2a$10$encodedPassword")).willReturn(true);
      given(passwordEncoder.encode("newPassw0rd!")).willReturn("$2a$10$encodedNewPassword");
      doThrow(new KeycloakException(KeycloakResponse.API_ERROR)).when(keycloakService).logoutUserSessions(keycloakId);

      userService.changePassword(keycloakId, testPassword, "newPassw0rd!");

      assertThat(testUser.getPasswordHash()).isEqualTo("$2a$10$encodedNewPassword");
      verify(userRepository).save(testUser);
    }

    @Test
    @DisplayName("현재 비밀번호가 틀리면 400 으로 막고 아무것도 바꾸지 않는다")
    void changePassword_WrongCurrent_Rejected() {
      given(userRepository.findByKeycloakId(keycloakId)).willReturn(Optional.of(testUser));
      given(passwordEncoder.matches("wrongPassword", "$2a$10$encodedPassword")).willReturn(false);

      assertThatThrownBy(() -> userService.changePassword(keycloakId, "wrongPassword", "newPassw0rd!"))
        .isInstanceOf(UserException.class)
        .hasMessage(UserResponse.INVALID_PASSWORD.getMessage());

      verify(keycloakService, never()).resetPassword(anyString(), anyString());
      assertThat(testUser.getPasswordHash()).isEqualTo("$2a$10$encodedPassword");
    }

    @Test
    @DisplayName("비밀번호가 없는 소셜 사용자는 대조 없이 같은 응답으로 막는다")
    void changePassword_SocialUser_Rejected() {
      ReflectionTestUtils.setField(testUser, "passwordHash", null);
      given(userRepository.findByKeycloakId(keycloakId)).willReturn(Optional.of(testUser));

      assertThatThrownBy(() -> userService.changePassword(keycloakId, "anything", "newPassw0rd!"))
        .isInstanceOf(UserException.class)
        .hasMessage(UserResponse.INVALID_PASSWORD.getMessage());

      verify(passwordEncoder, never()).matches(any(), any());
      verify(keycloakService, never()).resetPassword(anyString(), anyString());
    }

    @Test
    @DisplayName("Keycloak 변경이 실패하면 DB 해시도 그대로 둔다")
    void changePassword_KeycloakFailure_KeepsLocalHash() {
      given(userRepository.findByKeycloakId(keycloakId)).willReturn(Optional.of(testUser));
      given(passwordEncoder.matches(testPassword, "$2a$10$encodedPassword")).willReturn(true);
      doThrow(new KeycloakException(KeycloakResponse.API_ERROR)).when(keycloakService).resetPassword(keycloakId, "newPassw0rd!");

      assertThatThrownBy(() -> userService.changePassword(keycloakId, testPassword, "newPassw0rd!"))
        .isInstanceOf(UserException.class)
        .hasMessage(UserResponse.PASSWORD_CHANGE_FAILED.getMessage());

      assertThat(testUser.getPasswordHash()).isEqualTo("$2a$10$encodedPassword");
      verify(userRepository, never()).save(any());
      verify(keycloakService, never()).logoutUserSessions(anyString());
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
    @DisplayName("가입 중 Keycloak 사용자 생성이 실패하면 그 예외가 그대로 나고 저장하지 않는다")
    void register_UnexpectedKeycloakError() {
      given(userRepository.existsByEmailIgnoreCase(testEmail)).willReturn(false);
      KeycloakException failure = new KeycloakException(KeycloakResponse.USER_CREATE_FAILED);
      given(keycloakService.createUser(testEmail, testPassword)).willThrow(failure);

      assertThatThrownBy(() -> userService.registerUser(testEmail, testPassword, testNickname)).isSameAs(failure);
      verify(userRepository, never()).save(any());
    }

    @Test
    @DisplayName("Keycloak 생성 뒤 DB 저장이 실패하면 INTERNAL_SERVER_ERROR 이고 인증 메일을 보내지 않는다")
    void register_LocalSaveFails() {
      given(userRepository.existsByEmailIgnoreCase(testEmail)).willReturn(false);
      given(keycloakService.createUser(testEmail, testPassword)).willReturn(keycloakId);
      given(passwordEncoder.encode(testPassword)).willReturn("$2a$10$encoded");
      given(userRepository.save(any(User.class))).willThrow(new IllegalStateException("db down"));

      assertThatThrownBy(() -> userService.registerUser(testEmail, testPassword, testNickname))
        .isInstanceOf(UserException.class)
        .hasMessage(UserResponse.INTERNAL_SERVER_ERROR.getMessage());
      verify(userEmailService, never()).issueVerificationToken(any());
    }

    @Test
    @DisplayName("구글 사용자 동기화 저장이 실패하면 그 예외가 그대로 난다")
    void createUserFromKeycloak_SaveFails() {
      given(userRepository.existsByEmailIgnoreCase(testEmail)).willReturn(false);
      IllegalStateException failure = new IllegalStateException("db down");
      given(userRepository.save(any(User.class))).willThrow(failure);

      assertThatThrownBy(() -> userService.createUserFromKeycloak(keycloakId, testEmail, testNickname, true))
        .isSameAs(failure);
    }

    @Test
    @DisplayName("없는 사용자의 프로필은 고치지 않는다")
    void updateProfile_UserNotFound() {
      given(userRepository.findByKeycloakId(keycloakId)).willReturn(Optional.empty());

      assertThatThrownBy(() -> userService.updateProfile(keycloakId, new UpdateProfileRequestDto()))
        .isInstanceOf(UserException.class)
        .hasMessage(UserResponse.USER_NOT_FOUND.getMessage());
      verify(userRepository, never()).save(any());
    }

    @Test
    @DisplayName("관리자 비밀번호 변경은 DB 저장이 실패하면 Keycloak 비밀번호를 바꾸지 않는다")
    void adminUpdatePassword_LocalSaveFails() {
      given(userRepository.findById(1L)).willReturn(Optional.of(testUser));
      given(passwordEncoder.encode("N3w-pass!")).willReturn("$2a$10$encodedNewPassword");
      QueryTimeoutException failure = new QueryTimeoutException("db down");
      given(userRepository.save(testUser)).willThrow(failure);

      assertThatThrownBy(() -> userService.adminUpdatePassword(1L, "N3w-pass!")).isSameAs(failure);

      verify(keycloakService, never()).resetPassword(anyString(), anyString());
      verify(keycloakService, never()).logoutUserSessions(anyString());
    }

    @Test
    @DisplayName("관리자 비밀번호 변경은 Keycloak 이 실패하면 DB 비밀번호를 옛 해시로 되돌린다")
    void adminUpdatePassword_KeycloakFails() {
      given(userRepository.findById(1L)).willReturn(Optional.of(testUser));
      given(passwordEncoder.encode("N3w-pass!")).willReturn("$2a$10$encodedNewPassword");
      List<String> savedHashes = new ArrayList<>();
      given(userRepository.save(testUser)).willAnswer(invocation -> {
        savedHashes.add(testUser.getPasswordHash());
        return testUser;
      });
      doThrow(new KeycloakException(KeycloakResponse.API_ERROR)).when(keycloakService).resetPassword(keycloakId, "N3w-pass!");

      assertThatThrownBy(() -> userService.adminUpdatePassword(1L, "N3w-pass!"))
        .isInstanceOf(UserException.class)
        .hasMessage(UserResponse.INTERNAL_SERVER_ERROR.getMessage());

      assertThat(savedHashes).containsExactly("$2a$10$encodedNewPassword", "$2a$10$encodedPassword");
      assertThat(testUser.getPasswordHash()).isEqualTo("$2a$10$encodedPassword");
      verify(keycloakService, never()).logoutUserSessions(anyString());
    }

    @Test
    @DisplayName("관리자 비밀번호 변경에서 옛 해시 되돌리기까지 실패해도 같은 오류로 답한다")
    void adminUpdatePassword_RestoreFails() {
      given(userRepository.findById(1L)).willReturn(Optional.of(testUser));
      given(passwordEncoder.encode("N3w-pass!")).willReturn("$2a$10$encodedNewPassword");
      given(userRepository.save(testUser)).willReturn(testUser).willThrow(new QueryTimeoutException("db down"));
      doThrow(new KeycloakException(KeycloakResponse.API_ERROR)).when(keycloakService).resetPassword(keycloakId, "N3w-pass!");

      assertThatThrownBy(() -> userService.adminUpdatePassword(1L, "N3w-pass!"))
        .isInstanceOf(UserException.class)
        .hasMessage(UserResponse.INTERNAL_SERVER_ERROR.getMessage());

      verify(userRepository, times(2)).save(testUser);
    }
  }

  // 그 이름의 유일 제약 위반
  private static org.springframework.dao.DataIntegrityViolationException uniqueViolation(String constraint) {
    return new org.springframework.dao.DataIntegrityViolationException("dup",
      new org.hibernate.exception.ConstraintViolationException("dup", new java.sql.SQLException("dup", "23505"), constraint));
  }
}
