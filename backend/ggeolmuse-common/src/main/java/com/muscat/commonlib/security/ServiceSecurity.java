package com.muscat.commonlib.security;

import com.muscat.commonlib.filter.AdminAuditFilter;
import jakarta.servlet.http.HttpServletResponse;
import java.util.List;
import java.util.stream.Stream;
import org.springframework.context.ApplicationContext;
import org.springframework.core.env.Environment;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.authorization.AuthorizationManager;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.annotation.web.configurers.HeadersConfigurer.FrameOptionsConfig;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2ErrorCodes;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimNames;
import org.springframework.security.oauth2.jwt.JwtClaimValidator;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.oauth2.server.resource.web.BearerTokenAuthenticationEntryPoint;
import org.springframework.security.oauth2.server.resource.web.access.BearerTokenAccessDeniedHandler;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.security.web.access.intercept.RequestAuthorizationContext;

// 서블릿 서비스가 같이 쓰는 보안 설정 조각(서비스는 경로 규칙만 정함)
public final class ServiceSecurity {

  // API 문서 화면 경로
  public static final String[] SWAGGER_PATHS = {
    "/swagger-ui/**", "/swagger-ui.html", "/v3/api-docs/**", "/swagger-resources/**", "/webjars/**"
  };

  // 서비스 토큰(서비스 클라이언트의 서비스 계정)이 가진 Keycloak realm 역할
  public static final String SERVICE_ROLE = "service";

  // 서비스 사이 호출의 호출자별 클라이언트(realm 템플릿의 clientId)
  public static final String TRADE_CALLER = "ggeolmuse-service-trade";
  public static final String USER_CALLER = "ggeolmuse-service-user";
  public static final String BACKTEST_CALLER = "ggeolmuse-service-backtest";
  public static final String CHAT_CALLER = "ggeolmuse-service-chat";
  public static final String MARKET_CALLER = "ggeolmuse-service-market";
  public static final List<String> SERVICE_CALLERS =
    List.of(TRADE_CALLER, USER_CALLER, BACKTEST_CALLER, CHAT_CALLER, MARKET_CALLER);

  // 받는 토큰의 azp 기본값(이메일 로그인 · 구글 로그인 클라이언트)
  private static final String[] LOGIN_CLIENT_IDS = {"ggeolmuse-client", "ggeolmuse-frontend"};

  private ServiceSecurity() {
  }

  // realm JWKS 로 서명을 검사하고 iss · azp 허용 목록(keycloak.issuers · keycloak.client-ids · 호출자 서비스 클라이언트)과 이메일 인증을 보는 디코더
  public static JwtDecoder keycloakJwtDecoder(Environment environment) {
    String authServerUrl = environment.getProperty("KEYCLOAK_AUTH_SERVER_URL", "http://localhost:8080");
    String realm = environment.getProperty("KEYCLOAK_REALM", "muscathan");
    String realmUrl = authServerUrl + "/realms/" + realm;
    List<String> issuers = List.of(environment.getProperty("keycloak.issuers", String[].class, new String[]{realmUrl}));
    List<String> loginClientIds = List.of(environment.getProperty("keycloak.client-ids", String[].class, LOGIN_CLIENT_IDS));
    List<String> clientIds = Stream.concat(loginClientIds.stream(), SERVICE_CALLERS.stream()).toList();

    NimbusJwtDecoder decoder = NimbusJwtDecoder.withJwkSetUri(realmUrl + "/protocol/openid-connect/certs").build();
    decoder.setJwtValidator(JwtValidators.createDefaultWithValidators(List.of(
      new JwtClaimValidator<Object>(JwtClaimNames.ISS, iss -> iss != null && issuers.contains(iss.toString())),
      new JwtClaimValidator<Object>("azp", azp -> azp != null && clientIds.contains(azp.toString())),
      emailVerified(loginClientIds))));
    return decoder;
  }

  // 로그인 클라이언트로 받은 토큰은 email_verified 가 true 일 때만 통과
  private static OAuth2TokenValidator<Jwt> emailVerified(List<String> loginClientIds) {
    OAuth2Error error = new OAuth2Error(OAuth2ErrorCodes.INVALID_TOKEN, "The email_verified claim is not valid", null);
    return jwt -> {
      String azp = jwt.getClaimAsString("azp");
      boolean loginToken = azp != null && loginClientIds.contains(azp);
      return !loginToken || Boolean.TRUE.equals(jwt.getClaimAsBoolean("email_verified"))
        ? OAuth2TokenValidatorResult.success()
        : OAuth2TokenValidatorResult.failure(error);
    };
  }

  // 관리 포트로 받은 요청(헬스 · 지표)은 인증 없이 엶
  public static SecurityFilterChain managementChain(HttpSecurity http) throws Exception {
    int managementPort = managementPort(http.getSharedObject(ApplicationContext.class).getEnvironment());
    http
      .securityMatcher(request -> request.getLocalPort() == managementPort)
      .authorizeHttpRequests(auth -> auth
        .anyRequest().permitAll()
      )
      .csrf(AbstractHttpConfigurer::disable)
      .headers(headers -> headers
        .frameOptions(FrameOptionsConfig::disable)
      );
    return http.build();
  }

  // API 포트와 따로 둔 관리 포트(설정이 없거나 API 포트와 같으면 -1)
  static int managementPort(Environment environment) {
    Integer port = environment.getProperty("management.server.port", Integer.class);
    int serverPort = environment.getProperty("server.port", Integer.class, 8080);
    return port == null || port == serverPort ? -1 : port;
  }

  // API 체인 바탕: CSRF 끔 · CORS 기본 · 세션 없음 · 프레임 옵션 끔
  public static HttpSecurity statelessApi(HttpSecurity http) throws Exception {
    return http
      .csrf(AbstractHttpConfigurer::disable)
      .cors(Customizer.withDefaults())
      .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
      .headers(headers -> headers
        .frameOptions(FrameOptionsConfig::disable)
      );
  }

  // /api/internal/** 는 realm 역할 service 에 더해 경로마다 정한 호출자 클라이언트(azp)만, 목록에 없는 내부 경로는 막음
  public static SecurityFilterChain internalChain(HttpSecurity http, KeycloakJwtAuthenticationConverter converter,
                                                  InternalRoute... routes) throws Exception {
    statelessApi(http)
      .securityMatcher("/api/internal/**")
      .authorizeHttpRequests(auth -> {
        for (InternalRoute route : routes) {
          auth.requestMatchers(route.pattern()).access(calledBy(route.callers()));
        }
        auth.anyRequest().denyAll();
      })
      .oauth2ResourceServer(oauth2 -> oauth2
        .jwt(jwt -> jwt.jwtAuthenticationConverter(converter))
      );
    return http.build();
  }

  // realm 역할 service 를 가진 토큰 가운데 azp 가 호출자 목록에 있는 것만
  static AuthorizationManager<RequestAuthorizationContext> calledBy(List<String> callers) {
    return (authentication, context) -> {
      Authentication auth = authentication.get();
      boolean allowed = auth instanceof JwtAuthenticationToken token
        && auth.getAuthorities().stream().anyMatch(a -> SERVICE_ROLE.equals(a.getAuthority()))
        && callers.contains(token.getToken().getClaimAsString("azp"));
      return new AuthorizationDecision(allowed);
    };
  }

  // /api/admin/** 는 Keycloak realm 역할 admin 이 있어야 함
  public static SecurityFilterChain adminChain(HttpSecurity http, KeycloakJwtAuthenticationConverter converter)
    throws Exception {
    statelessApi(http)
      .securityMatcher("/api/admin/**")
      .authorizeHttpRequests(auth -> auth
        .anyRequest().hasAuthority("admin")
      )
      .oauth2ResourceServer(oauth2 -> oauth2
        .jwt(jwt -> jwt.jwtAuthenticationConverter(converter))
        .authenticationEntryPoint(auditedEntryPoint())
        .accessDeniedHandler(auditedAccessDeniedHandler())
      );
    return http.build();
  }

  // Bearer 기본 401 응답 뒤 막힌 관리자 쓰기 요청을 기록하는 진입점
  public static AuthenticationEntryPoint auditedEntryPoint() {
    AuthenticationEntryPoint delegate = new BearerTokenAuthenticationEntryPoint();
    return (request, response, exception) -> {
      delegate.commence(request, response, exception);
      AdminAuditFilter.logRejected(request, HttpServletResponse.SC_UNAUTHORIZED);
    };
  }

  // Bearer 기본 403 응답 뒤 막힌 관리자 쓰기 요청을 기록하는 처리기
  public static AccessDeniedHandler auditedAccessDeniedHandler() {
    AccessDeniedHandler delegate = new BearerTokenAccessDeniedHandler();
    return (request, response, exception) -> {
      delegate.handle(request, response, exception);
      AdminAuditFilter.logRejected(request, HttpServletResponse.SC_FORBIDDEN);
    };
  }
}
