package com.muscat.user.domain.user.service.impl;

import com.muscat.commonlib.config.KeycloakProperties;
import com.muscat.user.common.enums.response.KeycloakResponse;
import com.muscat.user.common.exception.KeycloakException;
import com.muscat.user.config.AppProperties;
import com.muscat.user.config.KeycloakAdminClientProperties;
import com.muscat.user.domain.user.dto.response.LoginResponseDto;
import com.muscat.user.domain.user.dto.response.TokenResponseDto;
import com.muscat.user.domain.user.service.KeycloakService;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.http.client.ClientHttpRequestFactoryBuilder;
import org.springframework.boot.http.client.HttpClientSettings;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.util.UriComponentsBuilder;
import org.springframework.web.util.UriUtils;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@Service
@Slf4j
public class KeycloakServiceImpl implements KeycloakService {

  private final KeycloakProperties keycloakProperties;
  private final AppProperties appProperties;
  private final KeycloakAdminClientProperties adminClientProperties;
  private final RestClient restClient;
  private final Clock clock;
  private static final ObjectMapper JSON = new ObjectMapper();
  // 비활성 계정 로그인의 Keycloak 오류 설명
  // 이보다 오래된 미인증 계정만 가입이 끊겨 남은 계정으로 봄(진행 중인 가입 제외)
  private static final Duration ABANDONED_AFTER = Duration.ofMinutes(10);
  private static final String ACCOUNT_DISABLED = "Account disabled";
  // Keycloak 호출의 연결 · 읽기 제한 시간
  private static final HttpClientSettings TIMEOUTS = HttpClientSettings.defaults()
    .withConnectTimeout(Duration.ofSeconds(5))
    .withReadTimeout(Duration.ofSeconds(10));
  private static final ParameterizedTypeReference<Map<String, Object>> JSON_OBJECT = new ParameterizedTypeReference<>() {
  };
  private static final ParameterizedTypeReference<List<Map<String, Object>>> JSON_ARRAY =
    new ParameterizedTypeReference<>() {
    };

  @Autowired
  public KeycloakServiceImpl(KeycloakProperties keycloakProperties, AppProperties appProperties,
                             KeycloakAdminClientProperties adminClientProperties, Clock clock) {
    this(keycloakProperties, appProperties, adminClientProperties,
      RestClient.builder().requestFactory(ClientHttpRequestFactoryBuilder.detect().build(TIMEOUTS)), clock);
  }

  KeycloakServiceImpl(KeycloakProperties keycloakProperties, AppProperties appProperties,
                      KeycloakAdminClientProperties adminClientProperties, RestClient.Builder restClientBuilder,
                      Clock clock) {
    this.keycloakProperties = keycloakProperties;
    this.appProperties = appProperties;
    this.adminClientProperties = adminClientProperties;
    this.restClient = restClientBuilder.build();
    this.clock = clock;
  }

  @Override
  public void warmUp() {
    getAdminToken();
  }

  @Override
  public TokenResponseDto login(String email, String password) {
    log.info("Keycloak 로그인 시도: {}", email);

    MultiValueMap<String, String> body = new LinkedMultiValueMap<>();
    body.add("grant_type", "password");
    body.add("client_id", keycloakProperties.getResource());
    body.add("client_secret", keycloakProperties.getCredentials().getSecret());
    body.add("username", email);
    body.add("password", password);

    LoginResponseDto response;
    try {
      response = postForm(getTokenUrl(), body).body(LoginResponseDto.class);
    } catch (HttpClientErrorException e) {
      // 비활성 계정은 400 "Account disabled", 틀린 비밀번호 · 잠금은 401 invalid_grant
      if (e.getResponseBodyAsString().contains(ACCOUNT_DISABLED)) {
        log.warn("Keycloak 로그인 거절 - 비활성 계정: {}", email);
        throw new KeycloakException(KeycloakResponse.LOGIN_ACCOUNT_DISABLED);
      }
      log.warn("Keycloak 로그인 거절 - HTTP {}: {}", e.getStatusCode().value(), email);
      throw new KeycloakException(KeycloakResponse.LOGIN_REJECTED);
    } catch (RestClientException e) {
      log.error("Keycloak 로그인 호출 오류: {}", e.getMessage());
      throw new KeycloakException(KeycloakResponse.API_ERROR);
    }

    log.info("Keycloak 로그인 성공: {}", email);
    return TokenResponseDto.from(Objects.requireNonNull(response));
  }

  @Override
  public TokenResponseDto exchangePkceCode(String code, String codeVerifier, String redirectUri) {
    // 인가 요청을 한 public client 로, secret 없이 verifier 로 증명
    MultiValueMap<String, String> body = new LinkedMultiValueMap<>();
    body.add("grant_type", "authorization_code");
    body.add("client_id", appProperties.getOauth().getPublicClientId());
    body.add("code", code);
    body.add("code_verifier", codeVerifier);
    body.add("redirect_uri", redirectUri);

    try {
      LoginResponseDto response = postForm(getTokenUrl(), body).body(LoginResponseDto.class);
      log.info("구글 로그인 코드 교환 성공");
      return TokenResponseDto.from(Objects.requireNonNull(response));
    } catch (HttpClientErrorException e) {
      log.warn("구글 로그인 코드 교환 실패 - HTTP {}: {}", e.getStatusCode(), e.getResponseBodyAsString());
      throw new KeycloakException(KeycloakResponse.CODE_EXCHANGE_FAILED);
    } catch (Exception e) {
      log.error("구글 로그인 코드 교환 중 오류: {}", e.getMessage(), e);
      throw new KeycloakException(KeycloakResponse.API_ERROR);
    }
  }

  @Override
  public String createUser(String email, String password) {
    return createUser(email, password, false);
  }

  private String createUser(String email, String password, boolean emailVerified) {
    // 1. Admin 토큰 획득
    String adminToken = getAdminToken();

    // 2. 사용자 생성 요청
    String userUrl = getAdminRealmUrl() + "/users";

    log.debug("Keycloak 사용자 생성 요청: {} | URL: {}", email, userUrl);

    Map<String, Object> userRequest = Map.of(
      "username", email,
      "email", email,
      "enabled", true,
      "emailVerified", emailVerified,
      "credentials", List.of(Map.of(
        "type", "password",
        "value", password,
        "temporary", false
      ))
    );

    Instant requestedAt = clock.instant();
    ResponseEntity<Void> response;
    try {
      response = adminRequest(HttpMethod.POST, userUrl, adminToken)
        .contentType(MediaType.APPLICATION_JSON)
        .body(userRequest)
        .retrieve()
        .toBodilessEntity();
    } catch (HttpClientErrorException.Conflict e) {
      log.warn("Keycloak 사용자 생성 거절 - 이미 있는 사용자: {}", email);
      throw new KeycloakException(KeycloakResponse.USER_ALREADY_EXISTS);
    } catch (HttpClientErrorException.BadRequest e) {
      log.warn("Keycloak 사용자 생성 거절 - 받지 않는 이메일: {}", email);
      throw new KeycloakException(KeycloakResponse.EMAIL_REJECTED);
    } catch (HttpClientErrorException e) {
      log.error("Keycloak 사용자 생성 거절 - HTTP {}: {}", e.getStatusCode().value(), email);
      throw new KeycloakException(KeycloakResponse.USER_CREATE_FAILED);
    } catch (RestClientException e) {
      log.error("Keycloak 사용자 생성 호출 오류: {} | {}", email, e.getMessage());
      deleteHalfCreatedQuietly(email, requestedAt);
      throw new KeycloakException(KeycloakResponse.USER_CREATE_FAILED);
    }

    // 3. Location 헤더에서 사용자 ID 추출
    String location = response.getHeaders().getFirst(HttpHeaders.LOCATION);
    if (location == null || location.trim().isEmpty()) {
      log.error("사용자 생성 응답에 Location 헤더가 없습니다: {}", email);
      throw new KeycloakException(KeycloakResponse.USER_CREATE_FAILED);
    }

    String keycloakId = location.substring(location.lastIndexOf('/') + 1);
    if (keycloakId.trim().isEmpty()) {
      log.error("Location 헤더에서 Keycloak ID 추출 실패: {} | Location: {}", email, location);
      throw new KeycloakException(KeycloakResponse.USER_CREATE_FAILED);
    }

    log.info("Keycloak 사용자 생성 완료: {} | ID: {}", email, keycloakId);
    return keycloakId;
  }

  @Override
  public void resetPassword(String keycloakId, String newPassword) {
    String passwordUrl = getAdminRealmUrl() + "/users/" + keycloakId + "/reset-password";

    log.debug("Keycloak 비밀번호 재설정 요청: {} | URL: {}", keycloakId, passwordUrl);

    Map<String, Object> passwordRequest = Map.of(
      "type", "password",
      "value", newPassword,
      "temporary", false
    );
    put(passwordUrl, passwordRequest, "비밀번호 재설정", keycloakId);

    log.info("Keycloak 사용자 비밀번호 재설정 완료: {}", keycloakId);
  }

  @Override
  public void setEnabled(String keycloakId, boolean enabled) {
    put(getAdminRealmUrl() + "/users/" + keycloakId, Map.of("enabled", enabled), "활성 상태 변경", keycloakId);

    log.info("Keycloak 사용자 활성 상태 변경: {} -> {}", keycloakId, enabled);
  }

  @Override
  public void markEmailVerified(String keycloakId) {
    put(getAdminRealmUrl() + "/users/" + keycloakId, Map.of("emailVerified", true), "이메일 인증 표시", keycloakId);

    log.info("Keycloak 사용자 이메일 인증 표시: {}", keycloakId);
  }

  @Override
  public void removePassword(String keycloakId) {
    String credentialsUrl = getAdminRealmUrl() + "/users/" + keycloakId + "/credentials";
    try {
      String adminToken = getAdminToken();
      List<Map<String, Object>> credentials = adminRequest(HttpMethod.GET, credentialsUrl, adminToken)
        .retrieve()
        .body(JSON_ARRAY);
      if (credentials == null) {
        return;
      }
      credentials.stream()
        .filter(credential -> "password".equals(credential.get("type")))
        .forEach(credential -> adminRequest(HttpMethod.DELETE, credentialsUrl + "/" + credential.get("id"), adminToken)
          .retrieve()
          .toBodilessEntity());
      log.info("Keycloak 사용자 비밀번호 지움: {}", keycloakId);
    } catch (RestClientException e) {
      log.error("Keycloak 비밀번호 지우기 실패: {} | {}", keycloakId, e.getMessage());
      throw new KeycloakException(KeycloakResponse.API_ERROR);
    }
  }

  // 관리자 토큰을 실은 사용자 관리 PUT(호출 오류는 API_ERROR 로)
  private void put(String url, Map<String, Object> body, String action, String keycloakId) {
    String adminToken = getAdminToken();
    try {
      adminRequest(HttpMethod.PUT, url, adminToken)
        .contentType(MediaType.APPLICATION_JSON)
        .body(body)
        .retrieve()
        .toBodilessEntity();
    } catch (RestClientException e) {
      log.error("Keycloak {} 실패: {} | {}", action, keycloakId, e.getMessage());
      throw new KeycloakException(KeycloakResponse.API_ERROR);
    }
  }

  @Override
  public String createAdminUser(String email, String password) {
    // 1. 이메일 인증된 사용자 생성
    String keycloakId = createUser(email, password, true);

    // 2. admin role 부여 (Keycloak realm role은 소문자)
    try {
      assignRealmRole(keycloakId, "admin");
      log.info("Keycloak admin 사용자 생성 및 role 할당 완료: {} | ID: {}", email, keycloakId);
      return keycloakId;

    } catch (Exception e) {
      log.error("Admin role 할당 실패, 사용자는 생성되었으나 권한 부여 실패: {} | ID: {}", email, keycloakId, e);
      throw new KeycloakException(KeycloakResponse.USER_CREATE_FAILED);
    }
  }

  @Override
  public void deleteUser(String keycloakId) {
    if (keycloakId == null || keycloakId.trim().isEmpty()) {
      log.warn("Keycloak ID가 null이거나 비어있음");
      return;
    }

    try {
      String adminToken = getAdminToken();
      String deleteUrl = getAdminRealmUrl() + "/users/" + keycloakId;

      log.info("Keycloak 사용자 삭제 시도: {} -> {}", keycloakId, deleteUrl);

      adminRequest(HttpMethod.DELETE, deleteUrl, adminToken).retrieve().toBodilessEntity();

      log.info("Keycloak 사용자 삭제 완료: {}", keycloakId);

    } catch (HttpClientErrorException e) {
      log.error("Keycloak 사용자 삭제 실패 - HTTP {}: {} | URL: {}",
        e.getStatusCode(), e.getResponseBodyAsString(), keycloakProperties.getAuthServerUrl());

      if (e.getStatusCode().value() == 404) {
        log.warn("Keycloak에서 사용자를 찾을 수 없음: {}", keycloakId);
        return; // 404는 이미 삭제된 것으로 간주
      }

      throw new KeycloakException(KeycloakResponse.USER_DELETE_FAILED);

    } catch (Exception e) {
      log.error("Keycloak 사용자 삭제 중 예상치 못한 오류: {} | Keycloak ID: {} | URL: {}",
        e.getMessage(), keycloakId, keycloakProperties.getAuthServerUrl(), e);
      throw new KeycloakException(KeycloakResponse.USER_DELETE_FAILED);
    }
  }

  // 생성 응답을 못 받았을 때 그 요청 뒤에 생긴 Keycloak 계정 지우기(못 찾거나 못 지우면 로그만)
  private void deleteHalfCreatedQuietly(String email, Instant requestedAt) {
    try {
      Map<String, Object> user = findUserByUsername(email);
      if (user == null) {
        return;
      }
      if (user.get("createdTimestamp") instanceof Number created && created.longValue() >= requestedAt.toEpochMilli()) {
        deleteUser((String) user.get("id"));
        log.warn("응답 없이 만들어진 Keycloak 사용자를 지움: {}", email);
      } else {
        log.warn("가입 요청 전부터 있던 Keycloak 사용자라 지우지 않음: {}", email);
      }
    } catch (KeycloakException e) {
      log.error("응답 없이 만들어졌을 수 있는 Keycloak 사용자를 못 지움: {}", email, e);
    }
  }

  @Override
  public String findUserIdByUsername(String username) {
    Map<String, Object> user = findUserByUsername(username);
    return user == null ? null : (String) user.get("id");
  }

  @Override
  public String findAbandonedUserId(String email) {
    Map<String, Object> user = findUserByUsername(email);
    if (user == null || !Boolean.FALSE.equals(user.get("emailVerified"))
      || !(user.get("createdTimestamp") instanceof Number created)) {
      return null;
    }
    String keycloakId = (String) user.get("id");
    if (hasSocialLogin(keycloakId)) {
      return null;
    }
    if (created.longValue() > clock.instant().minus(ABANDONED_AFTER).toEpochMilli()) {
      throw new KeycloakException(KeycloakResponse.SIGNUP_UNFINISHED);
    }
    return keycloakId;
  }

  // 구글 같은 소셜 로그인과 연결된 계정인지
  private boolean hasSocialLogin(String keycloakId) {
    try {
      List<Map<String, Object>> identities = adminRequest(HttpMethod.GET,
        getAdminRealmUrl() + "/users/" + keycloakId + "/federated-identity", getAdminToken())
        .retrieve()
        .body(JSON_ARRAY);
      return identities != null && !identities.isEmpty();
    } catch (RestClientException e) {
      log.error("Keycloak 소셜 연결 조회 실패: {} | Error: {}", keycloakId, e.getMessage(), e);
      throw new KeycloakException(KeycloakResponse.API_ERROR);
    }
  }

  // 사용자 이름이 정확히 같은 Keycloak 사용자의 표현(없으면 null)
  private Map<String, Object> findUserByUsername(String username) {
    try {
      String adminToken = getAdminToken();
      URI uri = UriComponentsBuilder.fromUriString(getAdminRealmUrl() + "/users")
        .queryParam("username", UriUtils.encode(username, StandardCharsets.UTF_8))
        .queryParam("exact", true)
        .build(true).toUri();
      List<Map<String, Object>> users = restClient.get()
        .uri(uri)
        .headers(headers -> headers.setBearerAuth(adminToken))
        .retrieve()
        .body(JSON_ARRAY);
      return users == null || users.isEmpty() ? null : users.getFirst();

    } catch (Exception e) {
      log.error("Keycloak 사용자 이름 조회 실패: {} | Error: {}", username, e.getMessage(), e);
      throw new KeycloakException(KeycloakResponse.API_ERROR);
    }
  }

  // 역할 표현은 사용자의 역할 매핑 API 에서 받음(realm 역할 목록은 view-realm 이 필요)
  @Override
  public void assignRealmRole(String keycloakId, String roleName) {
    try {
      String adminToken = getAdminToken();
      String mappingsUrl = getAdminRealmUrl() + "/users/" + keycloakId + "/role-mappings/realm";
      if (findRole(mappingsUrl, roleName, adminToken) != null) {
        log.info("이미 가진 Keycloak realm role: Role: {} | Keycloak ID: {}", roleName, keycloakId);
        return;
      }
      Map<String, Object> role = findRole(mappingsUrl + "/available", roleName, adminToken);
      if (role == null) {
        log.error("부여할 수 있는 Keycloak realm role 이 아님: {}", roleName);
        throw new KeycloakException(KeycloakResponse.API_ERROR);
      }

      adminRequest(HttpMethod.POST, mappingsUrl, adminToken)
        .contentType(MediaType.APPLICATION_JSON)
        .body(List.of(role))
        .retrieve()
        .toBodilessEntity();

      log.info("Keycloak realm role 할당 완료: Role: {} | Keycloak ID: {}", roleName, keycloakId);

    } catch (Exception e) {
      log.error("Keycloak realm role 할당 실패: {} | Role: {} | Error: {}", keycloakId, roleName,
        e.getMessage(), e);
      throw new KeycloakException(KeycloakResponse.API_ERROR);
    }
  }

  @Override
  public void removeRealmRole(String keycloakId, String roleName) {
    try {
      String adminToken = getAdminToken();
      String mappingsUrl = getAdminRealmUrl() + "/users/" + keycloakId + "/role-mappings/realm";
      Map<String, Object> role = findRole(mappingsUrl, roleName, adminToken);
      if (role == null) {
        log.info("이미 없는 Keycloak realm role: Role: {} | Keycloak ID: {}", roleName, keycloakId);
        return;
      }

      adminRequest(HttpMethod.DELETE, mappingsUrl, adminToken)
        .contentType(MediaType.APPLICATION_JSON)
        .body(List.of(role))
        .retrieve()
        .toBodilessEntity();

      log.info("Keycloak realm role 해제 완료: Role: {} | Keycloak ID: {}", roleName, keycloakId);

    } catch (Exception e) {
      log.error("Keycloak realm role 해제 실패: {} | Role: {} | Error: {}", keycloakId, roleName,
        e.getMessage(), e);
      throw new KeycloakException(KeycloakResponse.API_ERROR);
    }
  }

  @Override
  public void logoutUserSessions(String keycloakId) {
    try {
      adminRequest(HttpMethod.POST, getAdminRealmUrl() + "/users/" + keycloakId + "/logout", getAdminToken())
        .retrieve()
        .toBodilessEntity();

      log.info("Keycloak 사용자 세션 종료 완료: Keycloak ID: {}", keycloakId);

    } catch (Exception e) {
      log.error("Keycloak 사용자 세션 종료 실패: {} | Error: {}", keycloakId, e.getMessage(), e);
      throw new KeycloakException(KeycloakResponse.API_ERROR);
    }
  }

  // 역할 목록 API 에서 그 이름의 역할 표현(없으면 null)
  private Map<String, Object> findRole(String url, String roleName, String adminToken) {
    List<Map<String, Object>> roles = adminRequest(HttpMethod.GET, url, adminToken).retrieve().body(JSON_ARRAY);
    if (roles == null) {
      return null;
    }
    return roles.stream()
      .filter(role -> roleName.equals(role.get("name")))
      .findFirst()
      .orElse(null);
  }

  @Override
  public TokenResponseDto refreshToken(String refreshToken) {
    log.info("Keycloak 토큰 갱신 시도");

    MultiValueMap<String, String> body = new LinkedMultiValueMap<>();
    body.add("grant_type", "refresh_token");
    addClientFor(body, refreshToken);
    body.add("refresh_token", refreshToken);

    try {
      LoginResponseDto response = postForm(getTokenUrl(), body).body(LoginResponseDto.class);

      log.info("Keycloak 토큰 갱신 성공");
      return TokenResponseDto.from(Objects.requireNonNull(response));

    } catch (HttpClientErrorException e) {
      log.error("Keycloak 토큰 갱신 실패 - HTTP {}: {}",
        e.getStatusCode(), e.getResponseBodyAsString());
      throw new KeycloakException(KeycloakResponse.TOKEN_REFRESH_FAILED);
    } catch (Exception e) {
      log.error("Keycloak 토큰 갱신 중 예상치 못한 오류: {}", e.getMessage(), e);
      throw new KeycloakException(KeycloakResponse.API_ERROR);
    }
  }

  @Override
  public void logout(String refreshToken) {
    MultiValueMap<String, String> body = new LinkedMultiValueMap<>();
    addClientFor(body, refreshToken);
    body.add("refresh_token", refreshToken);

    try {
      postForm(getLogoutUrl(), body).toBodilessEntity();
      log.info("Keycloak 세션 종료");
    } catch (HttpClientErrorException.BadRequest e) {
      // 만료 · 종료된 세션의 400(invalid_grant)은 로그아웃 끝, client 인증 실패(401) 같은 설정 문제는 아래로
      log.warn("Keycloak 세션 종료 생략 - HTTP {}: {}", e.getStatusCode(), e.getResponseBodyAsString());
    } catch (Exception e) {
      log.error("Keycloak 세션 종료 중 오류: {}", e.getMessage(), e);
      throw new KeycloakException(KeycloakResponse.API_ERROR);
    }
  }

  private String getAdminToken() {
    try {
      log.debug("Keycloak Admin 토큰 요청");

      MultiValueMap<String, String> body = new LinkedMultiValueMap<>();
      body.add("grant_type", "client_credentials");
      body.add("client_id", adminClientProperties.getId());
      body.add("client_secret", adminClientProperties.getSecret());

      String token = extractAccessToken(postForm(getTokenUrl(), body).body(JSON_OBJECT), "Admin 토큰 획득");
      log.debug("Keycloak Admin 토큰 획득 성공");
      return token;

    } catch (HttpClientErrorException e) {
      log.error("Keycloak Admin 토큰 획득 실패 - HTTP {}: {}",
        e.getStatusCode(), e.getResponseBodyAsString());
      throw new KeycloakException(KeycloakResponse.API_ERROR);
    } catch (Exception e) {
      log.error("Keycloak Admin 토큰 획득 중 예상치 못한 오류: {}", e.getMessage(), e);
      throw new KeycloakException(KeycloakResponse.API_ERROR);
    }
  }

  private String getTokenUrl() {
    return keycloakProperties.getAuthServerUrl() + "/realms/" + keycloakProperties.getRealm()
      + "/protocol/openid-connect/token";
  }

  private String getLogoutUrl() {
    return keycloakProperties.getAuthServerUrl() + "/realms/" + keycloakProperties.getRealm()
      + "/protocol/openid-connect/logout";
  }

  // realm 관리 API 주소
  private String getAdminRealmUrl() {
    return keycloakProperties.getAuthServerUrl() + "/admin/realms/" + keycloakProperties.getRealm();
  }

  // refresh token 을 받은 client 로 전송(다르면 Keycloak 400 "Token client and authorized client don't match")
  // 구글 로그인은 브라우저가 public client 로 받아 secret 없이 보내고, 이메일 로그인은 여기서 받은 confidential client 다
  private void addClientFor(MultiValueMap<String, String> body, String refreshToken) {
    String publicClientId = appProperties.getOauth().getPublicClientId();
    if (publicClientId != null && publicClientId.equals(issuedFor(refreshToken))) {
      body.add("client_id", publicClientId);
      return;
    }
    body.add("client_id", keycloakProperties.getResource());
    body.add("client_secret", keycloakProperties.getCredentials().getSecret());
  }

  // 토큰을 받은 client(azp, 서명 검증은 Keycloak 몫이라 payload 만 읽음, 못 읽으면 null)
  private String issuedFor(String token) {
    try {
      String[] parts = token.split("\\.");
      if (parts.length < 2) {
        return null;
      }
      JsonNode payload = JSON.readTree(new String(Base64.getUrlDecoder().decode(parts[1]), StandardCharsets.UTF_8));
      return payload.path("azp").asText(null);
    } catch (Exception e) {
      return null;
    }
  }

  // 폼 본문 POST
  private RestClient.ResponseSpec postForm(String url, MultiValueMap<String, String> form) {
    return restClient.post()
      .uri(url)
      .contentType(MediaType.APPLICATION_FORM_URLENCODED)
      .body(form)
      .retrieve();
  }

  // 관리자 토큰을 실은 관리 API 요청
  private RestClient.RequestBodySpec adminRequest(HttpMethod method, String url, String adminToken) {
    return restClient.method(method)
      .uri(url)
      .headers(headers -> headers.setBearerAuth(adminToken));
  }

  private String extractAccessToken(Map<String, Object> body, String operation) {
    if (body == null) {
      log.error("{} 응답이 null입니다", operation);
      throw new KeycloakException(KeycloakResponse.API_ERROR);
    }

    String accessToken = (String) body.get("access_token");
    if (accessToken == null || accessToken.trim().isEmpty()) {
      // 토큰 값이 섞일 수 있는 응답 본문 대신 받은 칸 이름만
      log.error("{} 응답에 access_token이 없습니다: 받은 칸={}", operation, body.keySet());
      throw new KeycloakException(KeycloakResponse.API_ERROR);
    }

    log.info("{} 성공", operation);
    return accessToken;
  }
}
