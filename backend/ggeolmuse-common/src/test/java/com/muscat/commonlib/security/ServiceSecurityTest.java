package com.muscat.commonlib.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@WebMvcTest(controllers = ServiceSecurityTest.Probe.class)
@ContextConfiguration(classes = {ServiceSecurityTest.SecurityChains.class, ServiceSecurityTest.Probe.class})
@TestPropertySource(properties = "management.server.port=9090")
@DisplayName("서비스 보안 설정 조각")
class ServiceSecurityTest {

  @Autowired
  private MockMvc mockMvc;

  // 관리 포트 · 관리자 · 내부 · API 네 체인을 순서대로 둠
  @Configuration
  @EnableWebSecurity
  static class SecurityChains {

    // admin-token 은 realm 역할 admin, service-token · chat-token 은 realm 역할 service 를 가진 trade · chat 호출자 토큰으로 풂
    @Bean
    JwtDecoder jwtDecoder() {
      return token -> Jwt.withTokenValue(token)
        .header("alg", "none")
        .subject("user-1")
        .claim("azp", switch (token) {
          case "service-token" -> ServiceSecurity.TRADE_CALLER;
          case "chat-token" -> ServiceSecurity.CHAT_CALLER;
          default -> "ggeolmuse-client";
        })
        .claim("realm_access", Map.of("roles", switch (token) {
          case "admin-token" -> List.of("admin");
          case "service-token", "chat-token" -> List.of("service");
          default -> List.of();
        }))
        .build();
    }

    @Bean
    @Order(0)
    SecurityFilterChain management(HttpSecurity http) throws Exception {
      return ServiceSecurity.managementChain(http);
    }

    @Bean
    @Order(1)
    SecurityFilterChain admin(HttpSecurity http) throws Exception {
      return ServiceSecurity.adminChain(http, new KeycloakJwtAuthenticationConverter());
    }

    @Bean
    @Order(2)
    SecurityFilterChain internal(HttpSecurity http) throws Exception {
      return ServiceSecurity.internalChain(http, new KeycloakJwtAuthenticationConverter(),
        InternalRoute.of("/api/internal/things/**", ServiceSecurity.TRADE_CALLER));
    }

    @Bean
    @Order(3)
    SecurityFilterChain api(HttpSecurity http) throws Exception {
      ServiceSecurity.statelessApi(http)
        .authorizeHttpRequests(auth -> auth
          .requestMatchers(ServiceSecurity.SWAGGER_PATHS).permitAll()
          .anyRequest().authenticated()
        )
        .oauth2ResourceServer(oauth2 -> oauth2.jwt(Customizer.withDefaults()));
      return http.build();
    }
  }

  @RestController
  static class Probe {

    @GetMapping({"/api/admin/stats", "/api/internal/things", "/api/internal/other", "/api/things", "/swagger-ui/index.html",
      "/actuator/health"})
    String ok() {
      return "ok";
    }
  }

  @Test
  @DisplayName("내부 경로는 토큰이 없으면 401, realm 역할 service 가 없으면 관리자라도 403, 있으면 통과한다")
  void internalPathNeedsServiceRole() throws Exception {
    mockMvc.perform(get("/api/internal/things")).andExpect(status().isUnauthorized());
    mockMvc.perform(get("/api/internal/things").header("Authorization", "Bearer user-token"))
      .andExpect(status().isForbidden());
    mockMvc.perform(get("/api/internal/things").header("Authorization", "Bearer admin-token"))
      .andExpect(status().isForbidden());
    mockMvc.perform(get("/api/internal/things").header("Authorization", "Bearer service-token"))
      .andExpect(status().isOk());
  }

  @Test
  @DisplayName("내부 경로는 그 경로에 허용한 호출자의 서비스 토큰만 받고, 허용 목록에 없는 내부 경로는 막는다")
  void internalPathAllowsListedCallersOnly() throws Exception {
    mockMvc.perform(get("/api/internal/things").header("Authorization", "Bearer chat-token"))
      .andExpect(status().isForbidden());
    mockMvc.perform(get("/api/internal/other").header("Authorization", "Bearer service-token"))
      .andExpect(status().isForbidden());
  }

  @Test
  @DisplayName("관리 포트(9090) 요청은 토큰 없이 통과한다")
  void managementPortIsOpen() throws Exception {
    mockMvc.perform(get("/actuator/health").with(request -> {
      request.setLocalPort(9090);
      return request;
    })).andExpect(status().isOk());
  }

  @Test
  @DisplayName("관리자 경로는 토큰이 없으면 401, realm 역할 admin 이 없으면 403, 있으면 통과한다")
  void adminPathNeedsRealmRole() throws Exception {
    mockMvc.perform(get("/api/admin/stats")).andExpect(status().isUnauthorized());
    mockMvc.perform(get("/api/admin/stats").header("Authorization", "Bearer user-token")).andExpect(status().isForbidden());
    mockMvc.perform(get("/api/admin/stats").header("Authorization", "Bearer admin-token")).andExpect(status().isOk());
  }

  @Test
  @DisplayName("API 는 토큰이 있어야 하고 문서 경로는 토큰 없이 열린다")
  void apiNeedsTokenButDocsAreOpen() throws Exception {
    mockMvc.perform(get("/api/things")).andExpect(status().isUnauthorized());
    mockMvc.perform(get("/api/things").header("Authorization", "Bearer user-token")).andExpect(status().isOk());
    mockMvc.perform(get("/swagger-ui/index.html")).andExpect(status().isOk());
  }

  @Test
  @DisplayName("API 응답은 세션을 만들지 않고 프레임 금지 헤더를 넣지 않는다")
  void statelessWithoutFrameOptions() throws Exception {
    MvcResult result = mockMvc.perform(get("/api/things").header("Authorization", "Bearer user-token"))
      .andExpect(status().isOk())
      .andExpect(header().doesNotExist("X-Frame-Options"))
      .andReturn();

    assertThat(result.getRequest().getSession(false)).isNull();
  }
}
