package com.muscat.user.domain.user.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import com.muscat.commonlib.util.Hashes;
import com.muscat.user.common.enums.response.KeycloakResponse;
import com.muscat.user.common.enums.response.UserResponse;
import com.muscat.user.common.enums.type.AuthType;
import com.muscat.user.common.enums.type.UserRole;
import com.muscat.user.common.exception.AuthenticationException;
import com.muscat.user.common.exception.KeycloakException;
import com.muscat.user.common.exception.UserException;
import com.muscat.user.domain.user.dto.response.TokenResponseDto;
import com.muscat.user.domain.user.entity.PasswordResetToken;
import com.muscat.user.domain.user.entity.User;
import com.muscat.user.domain.user.repository.UserRepository;
import com.muscat.user.domain.user.service.KeycloakService;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;

@ExtendWith(MockitoExtension.class)
@DisplayName("로그인 · 토큰 갱신 · 로그아웃 단위 테스트")
class AuthServiceImplTest {

  @Mock
  private UserRepository userRepository;

  @Mock
  private KeycloakService keycloakService;

  @Mock
  private PasswordEncoder passwordEncoder;

  @Spy
  private Clock clock = Clock.systemDefaultZone();

  @InjectMocks
  private AuthServiceImpl authService;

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

  }

  @Nested
  @DisplayName("로그인 테스트")
  class LoginTests {

    private final TokenResponseDto issued = new TokenResponseDto("access", "refresh", 3600, 7200);

    @Test
    @DisplayName("Keycloak 이 비밀번호를 받아 주면 access · refresh token 을 그대로 돌려주고, 같은 DB 해시는 바꾸지 않는다")
    void login_Success() {
      ReflectionTestUtils.setField(testUser, "emailVerified", true);
      given(userRepository.findByEmailIgnoreCase(testEmail)).willReturn(Optional.of(testUser));
      given(keycloakService.login(testEmail, testPassword)).willReturn(issued);
      given(passwordEncoder.matches(testPassword, testUser.getPasswordHash())).willReturn(true);

      assertThat(authService.login(testEmail, testPassword)).isEqualTo(issued);

      verify(userRepository, never()).replacePasswordHash(any(), anyString(), anyString());
      verify(keycloakService, never()).logout(anyString());
    }

    @Test
    @DisplayName("Keycloak 이 받은 비밀번호와 DB 해시가 다르면 로그인하면서 DB 해시를 맞춘다")
    void login_StalePasswordHash_Replaced() {
      given(userRepository.findByEmailIgnoreCase(testEmail)).willReturn(Optional.of(testUser));
      given(keycloakService.login(testEmail, testPassword)).willReturn(issued);
      given(passwordEncoder.matches(testPassword, "$2a$10$encodedPassword")).willReturn(false);
      given(passwordEncoder.encode(testPassword)).willReturn("$2a$10$current");

      assertThat(authService.login(testEmail, testPassword)).isEqualTo(issued);

      verify(userRepository).replacePasswordHash(1L, "$2a$10$encodedPassword", "$2a$10$current");
    }

    @Test
    @DisplayName("DB 해시를 맞추다 실패해도 로그인은 된다")
    void login_HashReplaceFails_StillLogsIn() {
      given(userRepository.findByEmailIgnoreCase(testEmail)).willReturn(Optional.of(testUser));
      given(keycloakService.login(testEmail, testPassword)).willReturn(issued);
      given(passwordEncoder.encode(testPassword)).willReturn("$2a$10$current");
      given(userRepository.replacePasswordHash(any(), anyString(), anyString())).willThrow(new IllegalStateException("db"));

      assertThat(authService.login(testEmail, testPassword)).isEqualTo(issued);
    }

    @Test
    @DisplayName("비밀번호 해시가 없는 사용자에게는 해시를 만들지 않는다")
    void login_WithoutPasswordHash_NotCreated() {
      testUser.changePassword(null);
      given(userRepository.findByEmailIgnoreCase(testEmail)).willReturn(Optional.of(testUser));
      given(keycloakService.login(testEmail, testPassword)).willReturn(issued);

      assertThat(authService.login(testEmail, testPassword)).isEqualTo(issued);

      verify(userRepository, never()).replacePasswordHash(any(), any(), any());
    }

    @Test
    @DisplayName("존재하지 않는 사용자면 Keycloak 을 부르지 않고 인증 실패")
    void login_UserNotFound_ThrowsException() {
      given(userRepository.findByEmailIgnoreCase(testEmail)).willReturn(Optional.empty());

      assertThatThrownBy(() -> authService.login(testEmail, testPassword))
        .isInstanceOf(AuthenticationException.class)
        .hasMessage(UserResponse.INVALID_CREDENTIALS.getMessage());

      verify(keycloakService, never()).login(anyString(), anyString());
    }

    @Test
    @DisplayName("틀린 비밀번호는 Keycloak 이 거절해 잠금 횟수에 들어가고 인증 실패로 응답한다")
    void login_WrongPassword_CountedByKeycloak() {
      ReflectionTestUtils.setField(testUser, "emailVerified", true);
      given(userRepository.findByEmailIgnoreCase(testEmail)).willReturn(Optional.of(testUser));
      given(keycloakService.login(testEmail, "wrongPassword"))
        .willThrow(new KeycloakException(KeycloakResponse.LOGIN_REJECTED));

      assertThatThrownBy(() -> authService.login(testEmail, "wrongPassword"))
        .isInstanceOf(UserException.class)
        .hasMessage(UserResponse.INVALID_CREDENTIALS.getMessage());

      verify(keycloakService).login(testEmail, "wrongPassword");
      verify(passwordEncoder, never()).matches(anyString(), anyString());
      verify(userRepository, never()).updateLastLoginAt(any(), any());
    }

    @Test
    @DisplayName("비밀번호가 맞아도 이메일 미인증이면 받은 세션을 닫고 미인증으로 응답한다")
    void login_EmailNotVerified_ClosesSession() {
      ReflectionTestUtils.setField(testUser, "emailVerified", false);
      given(userRepository.findByEmailIgnoreCase(testEmail)).willReturn(Optional.of(testUser));
      given(keycloakService.login(testEmail, testPassword)).willReturn(issued);

      assertThatThrownBy(() -> authService.login(testEmail, testPassword))
        .isInstanceOf(UserException.class)
        .hasMessage(UserResponse.EMAIL_NOT_VERIFIED.getMessage());

      verify(keycloakService).logout("refresh");
      verify(userRepository, never()).updateLastLoginAt(any(), any());
    }

    @Test
    @DisplayName("미인증 사용자라도 비밀번호가 틀리면 인증 실패로 응답한다(가입 여부 노출 차단)")
    void login_EmailNotVerified_WrongPassword_HidesExistence() {
      ReflectionTestUtils.setField(testUser, "emailVerified", false);
      given(userRepository.findByEmailIgnoreCase(testEmail)).willReturn(Optional.of(testUser));
      given(keycloakService.login(testEmail, "wrongPassword"))
        .willThrow(new KeycloakException(KeycloakResponse.LOGIN_REJECTED));

      assertThatThrownBy(() -> authService.login(testEmail, "wrongPassword"))
        .isInstanceOf(UserException.class)
        .hasMessage(UserResponse.INVALID_CREDENTIALS.getMessage());
    }

    @Test
    @DisplayName("Keycloak 이 비활성 계정이라 답하면 DB 해시로 비밀번호가 맞을 때만 비활성으로 응답한다")
    void login_DisabledInKeycloak_RevealsOnlyWithPassword() {
      ReflectionTestUtils.setField(testUser, "emailVerified", true);
      testUser.changeEnabledStatus(false);
      given(userRepository.findByEmailIgnoreCase(testEmail)).willReturn(Optional.of(testUser));
      given(keycloakService.login(eq(testEmail), anyString()))
        .willThrow(new KeycloakException(KeycloakResponse.LOGIN_ACCOUNT_DISABLED));
      given(passwordEncoder.matches(testPassword, testUser.getPasswordHash())).willReturn(true);
      given(passwordEncoder.matches("wrongPassword", testUser.getPasswordHash())).willReturn(false);

      assertThatThrownBy(() -> authService.login(testEmail, testPassword))
        .isInstanceOf(UserException.class)
        .hasMessage(UserResponse.ACCOUNT_DISABLED.getMessage());
      assertThatThrownBy(() -> authService.login(testEmail, "wrongPassword"))
        .isInstanceOf(UserException.class)
        .hasMessage(UserResponse.INVALID_CREDENTIALS.getMessage());
    }

    @Test
    @DisplayName("DB 만 비활성이면 받은 세션을 닫고 비활성으로 응답한다")
    void login_DisabledLocally_ClosesSession() {
      ReflectionTestUtils.setField(testUser, "emailVerified", true);
      testUser.changeEnabledStatus(false);
      given(userRepository.findByEmailIgnoreCase(testEmail)).willReturn(Optional.of(testUser));
      given(keycloakService.login(testEmail, testPassword)).willReturn(issued);

      assertThatThrownBy(() -> authService.login(testEmail, testPassword))
        .isInstanceOf(UserException.class)
        .hasMessage(UserResponse.ACCOUNT_DISABLED.getMessage());

      verify(keycloakService).logout("refresh");
    }

    @Test
    @DisplayName("비밀번호 없는(구글) 사용자의 비밀번호 로그인은 Keycloak 이 거절해 인증 실패")
    void login_NoPasswordUser_Rejected() {
      ReflectionTestUtils.setField(testUser, "passwordHash", null);
      ReflectionTestUtils.setField(testUser, "emailVerified", true);
      given(userRepository.findByEmailIgnoreCase(testEmail)).willReturn(Optional.of(testUser));
      given(keycloakService.login(testEmail, testPassword))
        .willThrow(new KeycloakException(KeycloakResponse.LOGIN_REJECTED));

      assertThatThrownBy(() -> authService.login(testEmail, testPassword))
        .isInstanceOf(UserException.class)
        .hasMessage(UserResponse.INVALID_CREDENTIALS.getMessage());
    }

    @Test
    @DisplayName("로그인에 성공하면 마지막 로그인 시각을 남긴다")
    void login_Success_RecordsLastLogin() {
      ReflectionTestUtils.setField(testUser, "emailVerified", true);
      given(userRepository.findByEmailIgnoreCase(testEmail)).willReturn(Optional.of(testUser));
      given(keycloakService.login(testEmail, testPassword)).willReturn(issued);

      authService.login(testEmail, testPassword);

      verify(userRepository).updateLastLoginAt(eq(testUser.getId()), any(LocalDateTime.class));
    }

    @Test
    @DisplayName("마지막 로그인 시각을 못 남겨도 받은 토큰은 그대로 돌려준다")
    void login_LastLoginWriteFails_StillReturnsToken() {
      ReflectionTestUtils.setField(testUser, "emailVerified", true);
      given(userRepository.findByEmailIgnoreCase(testEmail)).willReturn(Optional.of(testUser));
      given(keycloakService.login(testEmail, testPassword)).willReturn(issued);
      willThrow(new org.springframework.dao.DataAccessResourceFailureException("db down"))
        .given(userRepository).updateLastLoginAt(any(), any());

      assertThat(authService.login(testEmail, testPassword)).isEqualTo(issued);
    }
  }

  @Nested
  @DisplayName("토큰 갱신 · 로그아웃 테스트")
  class TokenSessionTests {

    @Test
    @DisplayName("갱신은 Keycloak 이 준 두 토큰을 그대로 돌려준다")
    void refreshToken_ReturnsKeycloakTokens() {
      TokenResponseDto tokens = new TokenResponseDto("new-access", "new-refresh", 3600, 7200);
      given(keycloakService.refreshToken("old-refresh")).willReturn(tokens);

      assertThat(authService.refreshToken("old-refresh")).isEqualTo(tokens);
    }

    @Test
    @DisplayName("갱신이 실패하면 그 예외가 그대로 난다")
    void refreshToken_Failure_Rethrows() {
      given(keycloakService.refreshToken("expired"))
        .willThrow(new KeycloakException(KeycloakResponse.TOKEN_REFRESH_FAILED));

      assertThatThrownBy(() -> authService.refreshToken("expired"))
        .isInstanceOf(KeycloakException.class);
    }

    @Test
    @DisplayName("로그아웃은 Keycloak 세션 종료로 넘긴다")
    void logout_DelegatesToKeycloak() {
      authService.logout("refresh-1");

      verify(keycloakService).logout("refresh-1");
    }

    // 서명은 보지 않는 자리라 머리 · 내용만 맞춘 토큰
    private TokenResponseDto googleTokens(String subject) {
      java.util.Base64.Encoder encoder = java.util.Base64.getUrlEncoder().withoutPadding();
      String token = encoder.encodeToString("{\"alg\":\"RS256\"}".getBytes(java.nio.charset.StandardCharsets.UTF_8)) + "."
        + encoder.encodeToString(("{\"sub\":\"" + subject + "\"}").getBytes(java.nio.charset.StandardCharsets.UTF_8)) + ".c2ln";
      TokenResponseDto tokens = new TokenResponseDto(token, "r", 3600, 7200);
      given(keycloakService.exchangePkceCode("c", "v", "https://app.example/oauth/callback")).willReturn(tokens);
      return tokens;
    }

    @Test
    @DisplayName("구글로 로그인해도 마지막 로그인 시각을 남긴다")
    void exchangeGoogleCode_RecordsLastLogin() {
      TokenResponseDto tokens = googleTokens(keycloakId);
      given(userRepository.findByKeycloakId(keycloakId)).willReturn(Optional.of(testUser));

      assertThat(authService.exchangeGoogleCode("c", "v", "https://app.example/oauth/callback")).isEqualTo(tokens);
      verify(userRepository).updateLastLoginAt(eq(testUser.getId()), any(LocalDateTime.class));
    }

    @Test
    @DisplayName("구글 로그인의 마지막 로그인 시각을 못 남겨도 받은 토큰은 그대로 돌려준다")
    void exchangeGoogleCode_LastLoginFails_StillReturnsToken() {
      TokenResponseDto tokens = googleTokens(keycloakId);
      given(userRepository.findByKeycloakId(keycloakId))
        .willThrow(new org.springframework.dao.DataAccessResourceFailureException("db down"));

      assertThat(authService.exchangeGoogleCode("c", "v", "https://app.example/oauth/callback")).isEqualTo(tokens);
    }

    @Test
    @DisplayName("구글 인가 코드 교환은 Keycloak PKCE 교환으로 넘긴다")
    void exchangeGoogleCode_DelegatesToKeycloak() {
      TokenResponseDto tokens = new TokenResponseDto("a", "r", 3600, 7200);
      given(keycloakService.exchangePkceCode("c", "v", "https://app.example/oauth/callback")).willReturn(tokens);

      assertThat(authService.exchangeGoogleCode("c", "v", "https://app.example/oauth/callback")).isEqualTo(tokens);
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
    @DisplayName("Keycloak 로그인 호출 오류는 그 예외가 그대로 나고 마지막 로그인을 남기지 않는다")
    void login_KeycloakError_Rethrows() {
      given(userRepository.findByEmailIgnoreCase(testEmail)).willReturn(Optional.of(testUser));
      KeycloakException failure = new KeycloakException(KeycloakResponse.API_ERROR);
      given(keycloakService.login(testEmail, testPassword)).willThrow(failure);

      assertThatThrownBy(() -> authService.login(testEmail, testPassword)).isSameAs(failure);
      verify(userRepository, never()).updateLastLoginAt(any(), any());
    }
  }
}
