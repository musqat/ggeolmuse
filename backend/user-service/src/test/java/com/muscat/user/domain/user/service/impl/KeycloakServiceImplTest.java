package com.muscat.user.domain.user.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.client.ExpectedCount.once;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.muscat.commonlib.config.KeycloakProperties;
import com.muscat.user.common.enums.response.KeycloakResponse;
import com.muscat.user.common.exception.KeycloakException;
import com.muscat.user.config.AppProperties;
import com.muscat.user.config.KeycloakAdminClientProperties;
import com.muscat.user.domain.user.dto.response.TokenResponseDto;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.mock.http.client.MockClientHttpRequest;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.client.RequestMatcher;
import org.springframework.web.client.RestClient;

@ExtendWith(OutputCaptureExtension.class)
@DisplayName("KeycloakService 단위 테스트")
class KeycloakServiceImplTest {

  private static final Instant NOW = Instant.parse("2026-12-26T03:00:00Z");
  private static final String TEST_EMAIL = "test@example.com";
  private static final String TEST_PASSWORD = "password123";
  private static final String TEST_TOKEN = "eyJhbGciOiJSUzI1NiIsInR5cCI6IkpXVCJ9.test.token";
  private static final String TEST_KEYCLOAK_ID = "550e8400-e29b-41d4-a716-446655440000";
  private static final String AUTH_SERVER_URL = "http://localhost:8080";
  private static final String REALM = "test-realm";
  private static final String CLIENT_ID = "test-client";
  private static final String CLIENT_SECRET = "test-secret";
  private static final String TOKEN_URL = AUTH_SERVER_URL + "/realms/" + REALM + "/protocol/openid-connect/token";
  private static final String LOGOUT_URL = AUTH_SERVER_URL + "/realms/" + REALM + "/protocol/openid-connect/logout";
  private static final String USERS_URL = AUTH_SERVER_URL + "/admin/realms/" + REALM + "/users";
  private static final String USER_URL = USERS_URL + "/" + TEST_KEYCLOAK_ID;
  private static final String MAPPINGS_URL = USER_URL + "/role-mappings/realm";
  private static final String ADMIN_BEARER = "Bearer admin_access_token";
  private static final String ADMIN_ROLE = "{\"id\":\"role-1\",\"name\":\"admin\"}";

  private MockRestServiceServer keycloak;
  private KeycloakServiceImpl keycloakService;
  private KeycloakAdminClientProperties adminClientProperties;

  @BeforeEach
  void setUp() {
    KeycloakProperties keycloakProperties = new KeycloakProperties();
    keycloakProperties.setAuthServerUrl(AUTH_SERVER_URL);
    keycloakProperties.setRealm(REALM);
    keycloakProperties.setResource(CLIENT_ID);
    KeycloakProperties.Credentials credentials = new KeycloakProperties.Credentials();
    credentials.setSecret(CLIENT_SECRET);
    keycloakProperties.setCredentials(credentials);
    adminClientProperties = new KeycloakAdminClientProperties();

    RestClient.Builder builder = RestClient.builder();
    keycloak = MockRestServiceServer.bindTo(builder).build();
    keycloakService = new KeycloakServiceImpl(keycloakProperties, new AppProperties(), adminClientProperties, builder,
      Clock.fixed(NOW, ZoneOffset.UTC));
  }

  @AfterEach
  void verifyRequests() {
    keycloak.verify();
  }

  @Nested
  @DisplayName("웜업 테스트")
  class WarmUpTests {

    @Test
    @DisplayName("웜업은 토큰 주소에 관리 API 토큰을 한 번 요청한다")
    void warmUp_RequestsServiceToken() {
      keycloak.expect(once(), requestTo(TOKEN_URL))
        .andExpect(method(HttpMethod.POST))
        .andExpect(content().formDataContains(Map.of("grant_type", "client_credentials")))
        .andRespond(withSuccess(adminTokenBody(), MediaType.APPLICATION_JSON));

      keycloakService.warmUp();
    }

    @Test
    @DisplayName("관리 API 토큰은 사용자 관리 클라이언트로 받는다")
    void adminToken_UsesUserAdminClient() {
      adminClientProperties.setId("ggeolmuse-user-admin");
      adminClientProperties.setSecret("admin-secret");
      keycloak.expect(once(), requestTo(TOKEN_URL))
        .andExpect(content().formDataContains(Map.of("client_id", "ggeolmuse-user-admin", "client_secret", "admin-secret")))
        .andRespond(withSuccess(adminTokenBody(), MediaType.APPLICATION_JSON));

      keycloakService.warmUp();
    }

    @Test
    @DisplayName("이메일 로그인은 사용자 관리 클라이언트가 있어도 로그인 클라이언트로 한다")
    void login_UsesLoginClientEvenWithUserAdminClient() {
      adminClientProperties.setSecret("admin-secret");
      keycloak.expect(once(), requestTo(TOKEN_URL))
        .andExpect(content().formDataContains(Map.of("client_id", CLIENT_ID, "client_secret", CLIENT_SECRET)))
        .andRespond(withSuccess(tokenBody(TEST_TOKEN, "refresh_token", 300, 1800), MediaType.APPLICATION_JSON));

      keycloakService.login(TEST_EMAIL, TEST_PASSWORD);
    }
  }

  @Nested
  @DisplayName("로그인 테스트")
  class LoginTests {

    @Test
    @DisplayName("정상적으로 로그인되고 Keycloak 응답의 다른 필드는 무시한 채 access · refresh token 이 같이 반환된다")
    void login_Success() {
      keycloak.expect(once(), requestTo(TOKEN_URL))
        .andExpect(method(HttpMethod.POST))
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_FORM_URLENCODED))
        .andExpect(content().formDataContains(Map.of(
          "grant_type", "password", "username", TEST_EMAIL, "password", TEST_PASSWORD)))
        .andRespond(withSuccess("""
          {"access_token":"%s","expires_in":300,"refresh_expires_in":1800,"refresh_token":"refresh_token",
           "token_type":"Bearer","not-before-policy":0,"session_state":"s-1","scope":"openid email"}
          """.formatted(TEST_TOKEN), MediaType.APPLICATION_JSON));

      TokenResponseDto tokens = keycloakService.login(TEST_EMAIL, TEST_PASSWORD);

      assertThat(tokens).isEqualTo(new TokenResponseDto(TEST_TOKEN, "refresh_token", 300, 1800));
    }

    @Test
    @DisplayName("틀린 비밀번호 · 잠긴 계정(401 invalid_grant)은 로그인 거절로 바꾼다")
    void login_InvalidCredentials_Rejected() {
      keycloak.expect(once(), requestTo(TOKEN_URL))
        .andRespond(withStatus(HttpStatus.UNAUTHORIZED).contentType(MediaType.APPLICATION_JSON)
          .body("{\"error\":\"invalid_grant\",\"error_description\":\"Invalid user credentials\"}"));

      assertThatThrownBy(() -> keycloakService.login(TEST_EMAIL, "wrong_password"))
        .isInstanceOf(KeycloakException.class)
        .hasFieldOrPropertyWithValue("errorCode", KeycloakResponse.LOGIN_REJECTED.name());
    }

    @Test
    @DisplayName("비활성 계정(400 Account disabled)은 비활성으로 따로 알린다")
    void login_AccountDisabled_Reported() {
      keycloak.expect(once(), requestTo(TOKEN_URL))
        .andRespond(withStatus(HttpStatus.BAD_REQUEST).contentType(MediaType.APPLICATION_JSON)
          .body("{\"error\":\"invalid_grant\",\"error_description\":\"Account disabled\"}"));

      assertThatThrownBy(() -> keycloakService.login(TEST_EMAIL, TEST_PASSWORD))
        .isInstanceOf(KeycloakException.class)
        .hasFieldOrPropertyWithValue("errorCode", KeycloakResponse.LOGIN_ACCOUNT_DISABLED.name());
    }

    @Test
    @DisplayName("Keycloak 서버 오류 · 연결 오류는 호출 오류로 바꾼다")
    void login_ServerError_ApiError() {
      keycloak.expect(once(), requestTo(TOKEN_URL)).andRespond(withStatus(HttpStatus.BAD_GATEWAY));
      keycloak.expect(once(), requestTo(TOKEN_URL)).andRespond(withException(new IOException("connection reset")));

      for (int i = 0; i < 2; i++) {
        assertThatThrownBy(() -> keycloakService.login(TEST_EMAIL, TEST_PASSWORD))
          .isInstanceOf(KeycloakException.class)
          .hasFieldOrPropertyWithValue("errorCode", KeycloakResponse.API_ERROR.name());
      }
    }
  }

  @Nested
  @DisplayName("구글 로그인 PKCE 코드 교환 테스트")
  class ExchangePkceCodeTests {

    @Test
    @DisplayName("public client 로 secret 없이 code · code_verifier · redirect_uri 를 보내 두 토큰을 받는다")
    void exchangePkceCode_UsesPublicClientWithVerifier() {
      keycloak.expect(once(), requestTo(TOKEN_URL))
        .andExpect(content().formDataContains(Map.of(
          "grant_type", "authorization_code",
          "client_id", "ggeolmuse-frontend",
          "code", "code-1",
          "code_verifier", "verifier-1",
          "redirect_uri", "https://app.example/oauth/callback")))
        .andExpect(formWithout("client_secret"))
        .andRespond(withSuccess(tokenBody("a", "r", 3600, 7200), MediaType.APPLICATION_JSON));

      TokenResponseDto tokens = keycloakService.exchangePkceCode("code-1", "verifier-1", "https://app.example/oauth/callback");

      assertThat(tokens).isEqualTo(new TokenResponseDto("a", "r", 3600, 7200));
    }

    @Test
    @DisplayName("Keycloak 이 코드를 거절하면 CODE_EXCHANGE_FAILED")
    void exchangePkceCode_Rejected_Throws() {
      keycloak.expect(once(), requestTo(TOKEN_URL)).andRespond(withStatus(HttpStatus.BAD_REQUEST));

      assertThatThrownBy(() -> keycloakService.exchangePkceCode("used", "v", "https://app.example/oauth/callback"))
        .isInstanceOf(KeycloakException.class)
        .hasMessage(KeycloakResponse.CODE_EXCHANGE_FAILED.getMessage());
    }
  }

  @Nested
  @DisplayName("사용자 생성 테스트")
  class CreateUserTests {

    @Test
    @DisplayName("관리자 토큰으로 활성 · 이메일 인증 안 된 사용자를 만들고 Location 헤더의 ID 를 돌려준다")
    void createUser_Success() {
      expectAdminToken();
      keycloak.expect(once(), requestTo(USERS_URL))
        .andExpect(method(HttpMethod.POST))
        .andExpect(header(HttpHeaders.AUTHORIZATION, ADMIN_BEARER))
        .andExpect(jsonPath("$.username").value(TEST_EMAIL))
        .andExpect(jsonPath("$.enabled").value(true))
        .andExpect(jsonPath("$.emailVerified").value(false))
        .andExpect(jsonPath("$.credentials[0].value").value(TEST_PASSWORD))
        .andExpect(jsonPath("$.credentials[0].temporary").value(false))
        .andRespond(withStatus(HttpStatus.CREATED).location(URI.create(USER_URL)));

      assertThat(keycloakService.createUser(TEST_EMAIL, TEST_PASSWORD)).isEqualTo(TEST_KEYCLOAK_ID);
    }

    @Test
    @DisplayName("생성 응답을 못 받으면 Keycloak 에 만들어졌을 수 있는 계정을 찾아 지우고 생성 실패다")
    void createUser_NoResponse_DeletesHalfCreatedUser() {
      expectAdminToken();
      keycloak.expect(once(), requestTo(USERS_URL)).andExpect(method(HttpMethod.POST))
        .andRespond(withException(new IOException("read timed out")));
      expectAdminToken();
      keycloak.expect(once(), requestTo(USERS_URL + "?username=test%40example.com&exact=true"))
        .andRespond(withSuccess("[{\"id\":\"" + TEST_KEYCLOAK_ID + "\",\"createdTimestamp\":" + NOW.plusSeconds(1).toEpochMilli() + "}]",
          MediaType.APPLICATION_JSON));
      expectAdminToken();
      keycloak.expect(once(), requestTo(USER_URL)).andExpect(method(HttpMethod.DELETE)).andRespond(withStatus(HttpStatus.NO_CONTENT));

      assertThatThrownBy(() -> keycloakService.createUser(TEST_EMAIL, TEST_PASSWORD))
        .isInstanceOf(KeycloakException.class)
        .hasMessage(KeycloakResponse.USER_CREATE_FAILED.getMessage());
      keycloak.verify();
    }

    @Test
    @DisplayName("생성 응답을 못 받아도 요청 전부터 있던 계정은 지우지 않는다")
    void createUser_NoResponse_KeepsExistingUser() {
      expectAdminToken();
      keycloak.expect(once(), requestTo(USERS_URL)).andExpect(method(HttpMethod.POST))
        .andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));
      expectAdminToken();
      keycloak.expect(once(), requestTo(USERS_URL + "?username=test%40example.com&exact=true"))
        .andRespond(withSuccess("[{\"id\":\"" + TEST_KEYCLOAK_ID + "\",\"createdTimestamp\":" + NOW.minusSeconds(1).toEpochMilli() + "}]",
          MediaType.APPLICATION_JSON));

      assertThatThrownBy(() -> keycloakService.createUser(TEST_EMAIL, TEST_PASSWORD))
        .isInstanceOf(KeycloakException.class)
        .hasMessage(KeycloakResponse.USER_CREATE_FAILED.getMessage());
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource({
      "만든 지 오래된 미인증 계정, false, 3600, [], true",
      "이메일 인증된 계정, true, 3600, [], false",
      "구글과 연결된 계정, false, 3600, '[{\"identityProvider\":\"google\"}]', false",
    })
    @DisplayName("가입이 끊겨 남은 계정은 오래된 미인증 · 소셜 연결 없는 계정만 찾는다")
    void findAbandonedUserId(String name, boolean emailVerified, long ageSeconds, String socialLogins, boolean found) {
      expectAdminToken();
      keycloak.expect(once(), requestTo(USERS_URL + "?username=test%40example.com&exact=true"))
        .andRespond(withSuccess("[{\"id\":\"" + TEST_KEYCLOAK_ID + "\",\"emailVerified\":" + emailVerified
          + ",\"createdTimestamp\":" + NOW.minusSeconds(ageSeconds).toEpochMilli() + "}]", MediaType.APPLICATION_JSON));
      if (!emailVerified) {
        expectAdminToken();
        keycloak.expect(once(), requestTo(USER_URL + "/federated-identity"))
          .andRespond(withSuccess(socialLogins, MediaType.APPLICATION_JSON));
      }

      assertThat(keycloakService.findAbandonedUserId(TEST_EMAIL)).isEqualTo(found ? TEST_KEYCLOAK_ID : null);
      keycloak.verify();
    }

    @Test
    @DisplayName("만든 지 10분이 안 된 미인증 계정이면 앞선 가입이 끝나지 않았다고 막는다")
    void findAbandonedUserId_JustCreated_SignupUnfinished() {
      expectAdminToken();
      keycloak.expect(once(), requestTo(USERS_URL + "?username=test%40example.com&exact=true"))
        .andRespond(withSuccess("[{\"id\":\"" + TEST_KEYCLOAK_ID + "\",\"emailVerified\":false,\"createdTimestamp\":"
          + NOW.minusSeconds(60).toEpochMilli() + "}]", MediaType.APPLICATION_JSON));
      expectAdminToken();
      keycloak.expect(once(), requestTo(USER_URL + "/federated-identity"))
        .andRespond(withSuccess("[]", MediaType.APPLICATION_JSON));

      assertThatThrownBy(() -> keycloakService.findAbandonedUserId(TEST_EMAIL))
        .isInstanceOf(KeycloakException.class)
        .hasMessage(KeycloakResponse.SIGNUP_UNFINISHED.getMessage());
    }

    @Test
    @DisplayName("Keycloak 이 400 으로 거절한 생성은 쓸 수 없는 이메일이다")
    void createUser_BadRequest_EmailRejected() {
      expectAdminToken();
      keycloak.expect(once(), requestTo(USERS_URL)).andExpect(method(HttpMethod.POST)).andRespond(withStatus(HttpStatus.BAD_REQUEST));

      assertThatThrownBy(() -> keycloakService.createUser(TEST_EMAIL, TEST_PASSWORD))
        .isInstanceOf(KeycloakException.class)
        .hasMessage(KeycloakResponse.EMAIL_REJECTED.getMessage());
    }

    @Test
    @DisplayName("Keycloak 이 4xx 로 거절한 생성은 만들어진 계정을 찾지 않고 실패한다")
    void createUser_Rejected_SkipsCleanup() {
      expectAdminToken();
      keycloak.expect(once(), requestTo(USERS_URL)).andExpect(method(HttpMethod.POST)).andRespond(withStatus(HttpStatus.FORBIDDEN));

      assertThatThrownBy(() -> keycloakService.createUser(TEST_EMAIL, TEST_PASSWORD))
        .isInstanceOf(KeycloakException.class)
        .hasMessage(KeycloakResponse.USER_CREATE_FAILED.getMessage());
    }

    @Test
    @DisplayName("Location 헤더가 없거나 ID 를 못 꺼내면 생성 실패다")
    void createUser_BadLocationHeader_ThrowsException() {
      expectAdminToken();
      keycloak.expect(once(), requestTo(USERS_URL)).andRespond(withStatus(HttpStatus.CREATED));
      expectAdminToken();
      keycloak.expect(once(), requestTo(USERS_URL)).andRespond(withStatus(HttpStatus.CREATED).location(URI.create(USERS_URL + "/")));

      for (int i = 0; i < 2; i++) {
        assertThatThrownBy(() -> keycloakService.createUser(TEST_EMAIL, TEST_PASSWORD))
          .isInstanceOf(KeycloakException.class)
          .hasMessage(KeycloakResponse.USER_CREATE_FAILED.getMessage());
      }
    }

    @Test
    @DisplayName("Admin 토큰 획득 실패 시 사용자 생성 요청 없이 API_ERROR 다")
    void createUser_AdminTokenFailed_ThrowsException() {
      keycloak.expect(once(), requestTo(TOKEN_URL)).andRespond(withStatus(HttpStatus.UNAUTHORIZED));

      assertThatThrownBy(() -> keycloakService.createUser(TEST_EMAIL, TEST_PASSWORD))
        .isInstanceOf(KeycloakException.class)
        .hasMessage(KeycloakResponse.API_ERROR.getMessage());
    }

    @Test
    @DisplayName("사용자 생성이 409 면 이미 있는 사용자, 그 밖의 호출 오류는 생성 실패로 바꾼다")
    void createUser_Errors_Mapped() {
      expectAdminToken();
      keycloak.expect(once(), requestTo(USERS_URL)).andRespond(withStatus(HttpStatus.CONFLICT));
      expectAdminToken();
      keycloak.expect(once(), requestTo(USERS_URL)).andRespond(withException(new IOException("connection reset")));
      expectAdminToken();
      keycloak.expect(once(), requestTo(USERS_URL + "?username=test%40example.com&exact=true"))
        .andRespond(withSuccess("[]", MediaType.APPLICATION_JSON));

      assertThatThrownBy(() -> keycloakService.createUser(TEST_EMAIL, TEST_PASSWORD))
        .isInstanceOf(KeycloakException.class)
        .hasFieldOrPropertyWithValue("errorCode", KeycloakResponse.USER_ALREADY_EXISTS.name());
      assertThatThrownBy(() -> keycloakService.createUser(TEST_EMAIL, TEST_PASSWORD))
        .isInstanceOf(KeycloakException.class)
        .hasFieldOrPropertyWithValue("errorCode", KeycloakResponse.USER_CREATE_FAILED.name());
    }

    @Test
    @DisplayName("관리자 생성은 이메일 인증된 사용자를 만들고 admin 역할을 넣으며, 역할을 못 넣으면 USER_CREATE_FAILED 다")
    void createAdminUser() {
      expectAdminToken();
      keycloak.expect(once(), requestTo(USERS_URL))
        .andExpect(jsonPath("$.emailVerified").value(true))
        .andRespond(withStatus(HttpStatus.CREATED).location(URI.create(USER_URL)));
      expectAdminToken();
      keycloak.expect(once(), requestTo(MAPPINGS_URL)).andRespond(withSuccess("[]", MediaType.APPLICATION_JSON));
      keycloak.expect(once(), requestTo(MAPPINGS_URL + "/available"))
        .andRespond(withSuccess("[" + ADMIN_ROLE + "]", MediaType.APPLICATION_JSON));
      keycloak.expect(once(), requestTo(MAPPINGS_URL)).andExpect(method(HttpMethod.POST)).andRespond(withSuccess());

      expectAdminToken();
      keycloak.expect(once(), requestTo(USERS_URL)).andRespond(withStatus(HttpStatus.CREATED).location(URI.create(USER_URL)));
      expectAdminToken();
      keycloak.expect(once(), requestTo(MAPPINGS_URL)).andRespond(withSuccess("[]", MediaType.APPLICATION_JSON));
      keycloak.expect(once(), requestTo(MAPPINGS_URL + "/available")).andRespond(withSuccess("[]", MediaType.APPLICATION_JSON));

      assertThat(keycloakService.createAdminUser("admin@example.com", "Adm1n-pass!")).isEqualTo(TEST_KEYCLOAK_ID);
      assertThatThrownBy(() -> keycloakService.createAdminUser("admin@example.com", "Adm1n-pass!"))
        .isInstanceOf(KeycloakException.class)
        .hasMessage(KeycloakResponse.USER_CREATE_FAILED.getMessage());
    }
  }

  @Nested
  @DisplayName("사용자 삭제 테스트")
  class DeleteUserTests {

    @Test
    @DisplayName("관리자 토큰을 실어 Keycloak ID 의 사용자를 DELETE 한다")
    void deleteUser_SendsAdminToken() {
      expectAdminToken();
      keycloak.expect(once(), requestTo(USER_URL))
        .andExpect(method(HttpMethod.DELETE))
        .andExpect(header(HttpHeaders.AUTHORIZATION, ADMIN_BEARER))
        .andRespond(withStatus(HttpStatus.NO_CONTENT));

      keycloakService.deleteUser(TEST_KEYCLOAK_ID);
    }

    @Test
    @DisplayName("Keycloak ID 가 null 이거나 빈 문자열이면 요청하지 않는다")
    void deleteUser_BlankKeycloakId_DoesNothing() {
      keycloakService.deleteUser(null);
      keycloakService.deleteUser("   ");
    }

    @Test
    @DisplayName("404 응답이면 이미 지워진 것으로 보고 예외 없이 끝난다")
    void deleteUser_NotFound_NoException() {
      expectAdminToken();
      keycloak.expect(once(), requestTo(USER_URL)).andRespond(withStatus(HttpStatus.NOT_FOUND));

      keycloakService.deleteUser(TEST_KEYCLOAK_ID);
    }

    @Test
    @DisplayName("404 가 아닌 HTTP 오류 · 연결 오류는 USER_DELETE_FAILED 다")
    void deleteUser_OtherErrors_ThrowsException() {
      expectAdminToken();
      keycloak.expect(once(), requestTo(USER_URL)).andRespond(withStatus(HttpStatus.FORBIDDEN));
      expectAdminToken();
      keycloak.expect(once(), requestTo(USER_URL)).andRespond(withStatus(HttpStatus.INTERNAL_SERVER_ERROR));
      expectAdminToken();
      keycloak.expect(once(), requestTo(USER_URL)).andRespond(withException(new IOException("connection reset")));

      for (int i = 0; i < 3; i++) {
        assertThatThrownBy(() -> keycloakService.deleteUser(TEST_KEYCLOAK_ID))
          .isInstanceOf(KeycloakException.class)
          .hasMessage(KeycloakResponse.USER_DELETE_FAILED.getMessage());
      }
    }
  }

  @Nested
  @DisplayName("토큰 갱신 테스트")
  class RefreshTokenTests {

    @Test
    @DisplayName("refresh_token 으로 갱신하고 Keycloak 이 준 새 refresh token 까지 돌려준다")
    void refreshToken_ReturnsBothTokens() {
      keycloak.expect(once(), requestTo(TOKEN_URL))
        .andExpect(content().formDataContains(Map.of(
          "grant_type", "refresh_token", "refresh_token", "old-refresh", "client_id", CLIENT_ID)))
        .andRespond(withSuccess(tokenBody("new-access", "new-refresh", 3600, 7200), MediaType.APPLICATION_JSON));

      TokenResponseDto tokens = keycloakService.refreshToken("old-refresh");

      assertThat(tokens).isEqualTo(new TokenResponseDto("new-access", "new-refresh", 3600, 7200));
    }

    @Test
    @DisplayName("Keycloak 이 refresh token 을 거절하면 TOKEN_REFRESH_FAILED(다시 로그인)")
    void refreshToken_Rejected_Throws() {
      keycloak.expect(once(), requestTo(TOKEN_URL)).andRespond(withStatus(HttpStatus.BAD_REQUEST));

      assertThatThrownBy(() -> keycloakService.refreshToken("expired"))
        .isInstanceOf(KeycloakException.class)
        .hasMessage(KeycloakResponse.TOKEN_REFRESH_FAILED.getMessage());
    }

    @Test
    @DisplayName("Keycloak 연결이 끊기거나 5xx 면 API_ERROR(세션은 그대로 두고 다시 시도)")
    void refreshToken_KeycloakDown_ApiError() {
      keycloak.expect(once(), requestTo(TOKEN_URL)).andRespond(withException(new IOException("connection reset")));
      keycloak.expect(once(), requestTo(TOKEN_URL)).andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));

      for (int i = 0; i < 2; i++) {
        assertThatThrownBy(() -> keycloakService.refreshToken("old-refresh"))
          .isInstanceOf(KeycloakException.class)
          .hasMessage(KeycloakResponse.API_ERROR.getMessage());
      }
    }

    @Test
    @DisplayName("구글 로그인 토큰(azp=public client)은 그 client 로 secret 없이 갱신한다")
    void refreshToken_PublicClientToken_UsesPublicClient() {
      keycloak.expect(once(), requestTo(TOKEN_URL))
        .andExpect(content().formDataContains(Map.of("client_id", "ggeolmuse-frontend")))
        .andExpect(formWithout("client_secret"))
        .andRespond(withSuccess(tokenBody("a", "r", 3600, 7200), MediaType.APPLICATION_JSON));

      keycloakService.refreshToken(tokenIssuedFor("ggeolmuse-frontend"));
    }

    @Test
    @DisplayName("이메일 로그인 토큰(azp=confidential client)과 payload 를 못 읽는 토큰은 client 인증을 넣어 갱신한다")
    void refreshToken_ConfidentialToken_UsesClientSecret() {
      for (int i = 0; i < 2; i++) {
        keycloak.expect(once(), requestTo(TOKEN_URL))
          .andExpect(content().formDataContains(Map.of("client_id", CLIENT_ID, "client_secret", CLIENT_SECRET)))
          .andRespond(withSuccess(tokenBody("a", "r", 3600, 7200), MediaType.APPLICATION_JSON));
      }

      keycloakService.refreshToken(tokenIssuedFor(CLIENT_ID));
      keycloakService.refreshToken("header.%%%not-base64%%%.signature");
    }

    @Test
    @DisplayName("코드 교환 중 HTTP 오류가 아닌 예외는 API_ERROR 로 바꾼다")
    void exchangePkceCode_ConnectionError_ApiError() {
      keycloak.expect(once(), requestTo(TOKEN_URL)).andRespond(withException(new IOException("connection reset")));

      assertThatThrownBy(() -> keycloakService.exchangePkceCode("code", "verifier", "https://example.com/callback"))
        .isInstanceOf(KeycloakException.class)
        .hasMessage(KeycloakResponse.API_ERROR.getMessage());
    }
  }

  @Nested
  @DisplayName("로그아웃 테스트")
  class LogoutTests {

    @Test
    @DisplayName("realm 의 logout 엔드포인트에 client 인증과 refresh_token 을 보낸다")
    void logout_PostsToLogoutEndpoint() {
      keycloak.expect(once(), requestTo(LOGOUT_URL))
        .andExpect(method(HttpMethod.POST))
        .andExpect(content().formDataContains(Map.of(
          "refresh_token", "refresh-1", "client_id", CLIENT_ID, "client_secret", CLIENT_SECRET)))
        .andRespond(withStatus(HttpStatus.NO_CONTENT));

      keycloakService.logout("refresh-1");
    }

    @Test
    @DisplayName("만료 · 이미 종료된 세션(400)이면 예외 없이 끝난다")
    void logout_AlreadyEnded_Ignored() {
      keycloak.expect(once(), requestTo(LOGOUT_URL)).andRespond(withStatus(HttpStatus.BAD_REQUEST));

      keycloakService.logout("expired");
    }

    @Test
    @DisplayName("client 인증 실패(401) 같은 설정 문제는 API_ERROR 예외가 난다")
    void logout_ClientAuthFailure_Throws() {
      keycloak.expect(once(), requestTo(LOGOUT_URL)).andRespond(withStatus(HttpStatus.UNAUTHORIZED));

      assertThatThrownBy(() -> keycloakService.logout("refresh-1"))
        .isInstanceOf(KeycloakException.class)
        .hasMessage(KeycloakResponse.API_ERROR.getMessage());
    }

    @Test
    @DisplayName("구글 로그인 토큰은 public client 로 secret 없이 세션을 종료한다")
    void logout_PublicClientToken_UsesPublicClient() {
      keycloak.expect(once(), requestTo(LOGOUT_URL))
        .andExpect(content().formDataContains(Map.of("client_id", "ggeolmuse-frontend")))
        .andExpect(formWithout("client_secret"))
        .andRespond(withStatus(HttpStatus.NO_CONTENT));

      keycloakService.logout(tokenIssuedFor("ggeolmuse-frontend"));
    }
  }

  @Nested
  @DisplayName("사용자 관리 PUT")
  class AdminPutTests {

    @Test
    @DisplayName("비밀번호 재설정은 관리자 토큰으로 Keycloak ID 의 사용자 reset-password 에 영구 비밀번호를 보낸다")
    void resetPassword_PutsPermanentPassword() {
      expectAdminToken();
      keycloak.expect(once(), requestTo(USER_URL + "/reset-password"))
        .andExpect(method(HttpMethod.PUT))
        .andExpect(header(HttpHeaders.AUTHORIZATION, ADMIN_BEARER))
        .andExpect(content().json("{\"type\":\"password\",\"value\":\"N3w-pass!\",\"temporary\":false}"))
        .andRespond(withStatus(HttpStatus.NO_CONTENT));

      keycloakService.resetPassword(TEST_KEYCLOAK_ID, "N3w-pass!");
    }

    @Test
    @DisplayName("활성 상태 변경은 관리자 토큰으로 Keycloak ID 의 사용자에 enabled 만 보낸다")
    void setEnabled_PutsEnabledFlag() {
      expectAdminToken();
      keycloak.expect(once(), requestTo(USER_URL))
        .andExpect(method(HttpMethod.PUT))
        .andExpect(header(HttpHeaders.AUTHORIZATION, ADMIN_BEARER))
        .andExpect(content().json("{\"enabled\":false}"))
        .andRespond(withStatus(HttpStatus.NO_CONTENT));

      keycloakService.setEnabled(TEST_KEYCLOAK_ID, false);
    }

    @Test
    @DisplayName("비밀번호 지우기는 자격 증명 가운데 비밀번호만 지운다")
    void removePassword_DeletesPasswordCredentialOnly() {
      expectAdminToken();
      keycloak.expect(once(), requestTo(USER_URL + "/credentials"))
        .andExpect(method(HttpMethod.GET))
        .andExpect(header(HttpHeaders.AUTHORIZATION, ADMIN_BEARER))
        .andRespond(withSuccess("[{\"id\":\"otp-1\",\"type\":\"otp\"},{\"id\":\"pw-1\",\"type\":\"password\"}]",
          MediaType.APPLICATION_JSON));
      keycloak.expect(once(), requestTo(USER_URL + "/credentials/pw-1"))
        .andExpect(method(HttpMethod.DELETE))
        .andExpect(header(HttpHeaders.AUTHORIZATION, ADMIN_BEARER))
        .andRespond(withStatus(HttpStatus.NO_CONTENT));

      keycloakService.removePassword(TEST_KEYCLOAK_ID);
    }

    @Test
    @DisplayName("비밀번호 지우기의 호출 오류는 API_ERROR 로 바꾼다")
    void removePassword_Error_ApiError() {
      expectAdminToken();
      keycloak.expect(once(), requestTo(USER_URL + "/credentials")).andRespond(withStatus(HttpStatus.BAD_GATEWAY));

      assertThatThrownBy(() -> keycloakService.removePassword(TEST_KEYCLOAK_ID))
        .isInstanceOf(KeycloakException.class)
        .hasMessage(KeycloakResponse.API_ERROR.getMessage());
    }

    @Test
    @DisplayName("이메일 인증 표시는 관리자 토큰으로 Keycloak ID 의 사용자에 emailVerified 만 보낸다")
    void markEmailVerified_PutsEmailVerifiedFlag() {
      expectAdminToken();
      keycloak.expect(once(), requestTo(USER_URL))
        .andExpect(method(HttpMethod.PUT))
        .andExpect(header(HttpHeaders.AUTHORIZATION, ADMIN_BEARER))
        .andExpect(content().json("{\"emailVerified\":true}"))
        .andRespond(withStatus(HttpStatus.NO_CONTENT));

      keycloakService.markEmailVerified(TEST_KEYCLOAK_ID);
    }

    @Test
    @DisplayName("비밀번호 재설정 · 활성 상태 · 이메일 인증 표시의 호출 오류는 API_ERROR 로 바꾼다")
    void adminPut_Errors_ApiError() {
      for (int i = 0; i < 3; i++) {
        expectAdminToken();
        keycloak.expect(once(), requestTo(startsWith(USER_URL)))
          .andRespond(withStatus(HttpStatus.BAD_GATEWAY));
      }

      assertThatThrownBy(() -> keycloakService.resetPassword(TEST_KEYCLOAK_ID, "N3w-pass!"))
        .isInstanceOf(KeycloakException.class)
        .hasFieldOrPropertyWithValue("errorCode", KeycloakResponse.API_ERROR.name());
      assertThatThrownBy(() -> keycloakService.setEnabled(TEST_KEYCLOAK_ID, false))
        .isInstanceOf(KeycloakException.class)
        .hasFieldOrPropertyWithValue("errorCode", KeycloakResponse.API_ERROR.name());
      assertThatThrownBy(() -> keycloakService.markEmailVerified(TEST_KEYCLOAK_ID))
        .isInstanceOf(KeycloakException.class)
        .hasFieldOrPropertyWithValue("errorCode", KeycloakResponse.API_ERROR.name());
    }

    @Test
    @DisplayName("관리자 토큰 응답이 비었거나 access_token 이 없거나 연결이 끊기면 PUT 없이 API_ERROR 다")
    void adminToken_BadResponse_ApiError() {
      keycloak.expect(once(), requestTo(TOKEN_URL)).andRespond(withSuccess());
      keycloak.expect(once(), requestTo(TOKEN_URL))
        .andRespond(withSuccess("{\"token_type\":\"Bearer\"}", MediaType.APPLICATION_JSON));
      keycloak.expect(once(), requestTo(TOKEN_URL)).andRespond(withException(new IOException("connection reset")));

      for (int i = 0; i < 3; i++) {
        assertThatThrownBy(() -> keycloakService.resetPassword(TEST_KEYCLOAK_ID, "N3w-pass!"))
          .isInstanceOf(KeycloakException.class)
          .hasMessage(KeycloakResponse.API_ERROR.getMessage());
      }
    }

    @Test
    @DisplayName("관리자 토큰 응답에 access_token 이 없으면 로그에 받은 칸 이름만 남기고 값은 남기지 않는다")
    void adminToken_MissingAccessToken_LogsKeysOnly(CapturedOutput output) {
      keycloak.expect(once(), requestTo(TOKEN_URL))
        .andRespond(withSuccess("{\"refresh_token\":\"leaked-refresh-value\",\"token_type\":\"Bearer\"}",
          MediaType.APPLICATION_JSON));

      assertThatThrownBy(() -> keycloakService.resetPassword(TEST_KEYCLOAK_ID, "N3w-pass!"))
        .isInstanceOf(KeycloakException.class);

      assertThat(output).contains("refresh_token").doesNotContain("leaked-refresh-value");
    }
  }

  @Nested
  @DisplayName("realm role 부여 · 해제")
  class RealmRoleTests {

    @Test
    @DisplayName("사용자에게 부여할 수 있는 역할 중 그 역할을 사용자 역할 매핑에 추가하고, realm 역할 목록은 읽지 않는다")
    void assignRealmRole_PostsRoleMapping() {
      expectAdminToken();
      keycloak.expect(once(), requestTo(MAPPINGS_URL))
        .andExpect(method(HttpMethod.GET))
        .andExpect(header(HttpHeaders.AUTHORIZATION, ADMIN_BEARER))
        .andRespond(withSuccess("[]", MediaType.APPLICATION_JSON));
      keycloak.expect(once(), requestTo(MAPPINGS_URL + "/available"))
        .andExpect(method(HttpMethod.GET))
        .andRespond(withSuccess("[{\"id\":\"role-2\",\"name\":\"user\"}," + ADMIN_ROLE + "]", MediaType.APPLICATION_JSON));
      keycloak.expect(once(), requestTo(MAPPINGS_URL))
        .andExpect(method(HttpMethod.POST))
        .andExpect(header(HttpHeaders.AUTHORIZATION, ADMIN_BEARER))
        .andExpect(content().json("[" + ADMIN_ROLE + "]"))
        .andRespond(withStatus(HttpStatus.NO_CONTENT));

      keycloakService.assignRealmRole(TEST_KEYCLOAK_ID, "admin");
    }

    @Test
    @DisplayName("이미 그 역할을 가진 사용자면 다시 넣지 않는다")
    void assignRealmRole_AlreadyMapped_NoPost() {
      expectAdminToken();
      keycloak.expect(once(), requestTo(MAPPINGS_URL)).andRespond(withSuccess("[" + ADMIN_ROLE + "]", MediaType.APPLICATION_JSON));

      keycloakService.assignRealmRole(TEST_KEYCLOAK_ID, "admin");
    }

    @Test
    @DisplayName("부여할 수 있는 역할에 없거나 조회가 실패하면 역할을 추가하지 않고 API_ERROR 다")
    void assignRealmRole_RoleMissing_ApiError() {
      expectAdminToken();
      keycloak.expect(once(), requestTo(MAPPINGS_URL)).andRespond(withSuccess("[]", MediaType.APPLICATION_JSON));
      keycloak.expect(once(), requestTo(MAPPINGS_URL + "/available")).andRespond(withSuccess("[]", MediaType.APPLICATION_JSON));
      expectAdminToken();
      keycloak.expect(once(), requestTo(MAPPINGS_URL)).andRespond(withSuccess("[]", MediaType.APPLICATION_JSON));
      keycloak.expect(once(), requestTo(MAPPINGS_URL + "/available")).andRespond(withStatus(HttpStatus.NOT_FOUND));

      for (int i = 0; i < 2; i++) {
        assertThatThrownBy(() -> keycloakService.assignRealmRole(TEST_KEYCLOAK_ID, "admin"))
          .isInstanceOf(KeycloakException.class)
          .hasMessage(KeycloakResponse.API_ERROR.getMessage());
      }
    }

    @Test
    @DisplayName("사용자가 가진 realm 역할에서 그 역할을 찾아 본문에 담고 역할 매핑에서 DELETE 한다")
    void removeRealmRole_DeletesRoleMapping() {
      expectAdminToken();
      keycloak.expect(once(), requestTo(MAPPINGS_URL))
        .andExpect(method(HttpMethod.GET))
        .andRespond(withSuccess("[" + ADMIN_ROLE + "]", MediaType.APPLICATION_JSON));
      keycloak.expect(once(), requestTo(MAPPINGS_URL))
        .andExpect(method(HttpMethod.DELETE))
        .andExpect(header(HttpHeaders.AUTHORIZATION, ADMIN_BEARER))
        .andExpect(content().json("[" + ADMIN_ROLE + "]"))
        .andRespond(withStatus(HttpStatus.NO_CONTENT));

      keycloakService.removeRealmRole(TEST_KEYCLOAK_ID, "admin");
    }

    @Test
    @DisplayName("그 역할이 없는 사용자면 지우지 않는다")
    void removeRealmRole_NotMapped_NoDelete() {
      expectAdminToken();
      keycloak.expect(once(), requestTo(MAPPINGS_URL)).andRespond(withSuccess("[]", MediaType.APPLICATION_JSON));

      keycloakService.removeRealmRole(TEST_KEYCLOAK_ID, "admin");
    }

    @Test
    @DisplayName("역할 해제 실패 시 Keycloak 예외가 발생한다")
    void removeRealmRole_Fails_Throws() {
      expectAdminToken();
      keycloak.expect(once(), requestTo(MAPPINGS_URL)).andRespond(withSuccess("[" + ADMIN_ROLE + "]", MediaType.APPLICATION_JSON));
      keycloak.expect(once(), requestTo(MAPPINGS_URL)).andRespond(withException(new IOException("down")));

      assertThatThrownBy(() -> keycloakService.removeRealmRole(TEST_KEYCLOAK_ID, "admin"))
        .isInstanceOf(KeycloakException.class);
    }
  }

  @Nested
  @DisplayName("사용자 이름 조회 · 사용자 세션 종료")
  class UserLookupAndSessionTests {

    @Test
    @DisplayName("사용자 이름이 정확히 같은 Keycloak 사용자의 ID 를 돌려주고, 없으면 null, 조회가 실패하면 Keycloak 오류다")
    void findUserIdByUsername() {
      expectAdminToken();
      keycloak.expect(once(), requestTo(USERS_URL + "?username=found%40example.com&exact=true"))
        .andExpect(method(HttpMethod.GET))
        .andExpect(header(HttpHeaders.AUTHORIZATION, ADMIN_BEARER))
        .andRespond(withSuccess("[{\"id\":\"" + TEST_KEYCLOAK_ID + "\",\"username\":\"found@example.com\"}]",
          MediaType.APPLICATION_JSON));
      expectAdminToken();
      keycloak.expect(once(), requestTo(USERS_URL + "?username=none%40example.com&exact=true"))
        .andRespond(withSuccess("[]", MediaType.APPLICATION_JSON));
      expectAdminToken();
      keycloak.expect(once(), requestTo(USERS_URL + "?username=down%40example.com&exact=true"))
        .andRespond(withException(new IOException("down")));

      assertThat(keycloakService.findUserIdByUsername("found@example.com")).isEqualTo(TEST_KEYCLOAK_ID);
      assertThat(keycloakService.findUserIdByUsername("none@example.com")).isNull();
      assertThatThrownBy(() -> keycloakService.findUserIdByUsername("down@example.com"))
        .isInstanceOf(KeycloakException.class);
    }

    @Test
    @DisplayName("사용자 이름의 예약 문자까지 인코딩해 사용자 목록 주소의 쿼리 값 하나로 보낸다")
    void findUserIdByUsername_EncodesUsername() {
      expectAdminToken();
      keycloak.expect(once(), requestTo(USERS_URL + "?username=admin%2Bops%26exact%3Dfalse%40example.com&exact=true"))
        .andRespond(withSuccess("[{\"id\":\"" + TEST_KEYCLOAK_ID + "\"}]", MediaType.APPLICATION_JSON));

      assertThat(keycloakService.findUserIdByUsername("admin+ops&exact=false@example.com")).isEqualTo(TEST_KEYCLOAK_ID);
    }

    @Test
    @DisplayName("사용자 세션 전체를 종료하는 admin logout 을 POST 한다")
    void logoutUserSessions_PostsUserLogout() {
      expectAdminToken();
      keycloak.expect(once(), requestTo(USER_URL + "/logout"))
        .andExpect(method(HttpMethod.POST))
        .andExpect(header(HttpHeaders.AUTHORIZATION, ADMIN_BEARER))
        .andRespond(withStatus(HttpStatus.NO_CONTENT));

      keycloakService.logoutUserSessions(TEST_KEYCLOAK_ID);
    }

    @Test
    @DisplayName("세션 종료 실패 시 Keycloak 예외가 발생한다")
    void logoutUserSessions_Fails_Throws() {
      expectAdminToken();
      keycloak.expect(once(), requestTo(USER_URL + "/logout")).andRespond(withException(new IOException("down")));

      assertThatThrownBy(() -> keycloakService.logoutUserSessions(TEST_KEYCLOAK_ID))
        .isInstanceOf(KeycloakException.class);
    }
  }

  // 관리자 토큰 요청과 그 응답
  private void expectAdminToken() {
    keycloak.expect(once(), requestTo(TOKEN_URL))
      .andExpect(content().formDataContains(Map.of("grant_type", "client_credentials")))
      .andRespond(withSuccess(adminTokenBody(), MediaType.APPLICATION_JSON));
  }

  private static String adminTokenBody() {
    return "{\"access_token\":\"admin_access_token\",\"expires_in\":300,\"token_type\":\"Bearer\"}";
  }

  private static String tokenBody(String access, String refresh, int expiresIn, int refreshExpiresIn) {
    return """
      {"access_token":"%s","refresh_token":"%s","expires_in":%d,"refresh_expires_in":%d,"token_type":"Bearer"}
      """.formatted(access, refresh, expiresIn, refreshExpiresIn);
  }

  // 폼 본문에 그 이름의 값이 없는 요청
  private static RequestMatcher formWithout(String name) {
    return request -> assertThat(((MockClientHttpRequest) request).getBodyAsString()).doesNotContain(name + "=");
  }

  // azp 만 든 JWT 모양 문자열(서명은 Keycloak 이 보니 여기서는 안 본다)
  private static String tokenIssuedFor(String azp) {
    String payload = Base64.getUrlEncoder().withoutPadding()
      .encodeToString(("{\"azp\":\"" + azp + "\",\"typ\":\"Refresh\"}").getBytes(StandardCharsets.UTF_8));
    return "header." + payload + ".signature";
  }
}
