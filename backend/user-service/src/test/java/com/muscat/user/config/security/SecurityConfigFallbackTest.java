package com.muscat.user.config.security;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@WebMvcTest(SecurityConfigFallbackTest.OutsideController.class)
@ContextConfiguration(classes = {SecurityConfigFallbackTest.OutsideController.class, SecurityConfig.class})
@ActiveProfiles("test")
@DisplayName("보안 체인 밖 경로")
class SecurityConfigFallbackTest {

  // 정한 체인(사용자 · 계좌 · 내부 · 관리자) 어디에도 안 걸리는 경로
  @RestController
  static class OutsideController {
    @GetMapping({"/api/other/ping", "/actuator-like"})
    String ping() {
      return "pong";
    }
  }

  @Autowired
  private MockMvc mockMvc;

  @MockitoBean
  private AuthUtil authUtil;

  @Test
  @DisplayName("체인 밖 경로는 토큰이 없어도 · 사용자 토큰이 있어도 거부한다")
  void outsidePaths_Denied() throws Exception {
    mockMvc.perform(get("/api/other/ping")).andExpect(status().isForbidden());
    mockMvc.perform(get("/actuator-like")).andExpect(status().isForbidden());
    mockMvc.perform(get("/api/other/ping").with(jwt())).andExpect(status().isForbidden());
  }
}
