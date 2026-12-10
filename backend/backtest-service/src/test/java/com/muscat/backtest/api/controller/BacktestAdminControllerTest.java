package com.muscat.backtest.api.controller;

import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.muscat.backtest.common.exception.GlobalExceptionHandler;
import com.muscat.backtest.config.SecurityConfig;
import com.muscat.backtest.domain.dto.response.BacktestStatsResponse;
import com.muscat.backtest.domain.dto.response.BacktestStatsResponse.ModeSymbol;
import com.muscat.backtest.domain.dto.response.BacktestStatsResponse.Ranked;
import com.muscat.backtest.domain.service.BacktestStatsService;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.HttpHeaders;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(BacktestAdminController.class)
@ContextConfiguration(classes = {BacktestAdminController.class, GlobalExceptionHandler.class, SecurityConfig.class})
@ActiveProfiles("test")
@DisplayName("BacktestAdminController 통계")
class BacktestAdminControllerTest {

  private static final String URL = "/api/admin/backtest/stats";
  private static final String ADMIN = "admin-token";
  private static final String USER = "user-token";

  @Autowired
  private MockMvc mockMvc;

  @MockitoBean
  private BacktestStatsService backtestStatsService;

  @MockitoBean
  private JwtDecoder jwtDecoder;

  @BeforeEach
  void decodeTokens() {
    given(jwtDecoder.decode(ADMIN)).willReturn(token(ADMIN, List.of("user", "admin")));
    given(jwtDecoder.decode(USER)).willReturn(token(USER, List.of("user")));
  }

  private static Jwt token(String value, List<String> roles) {
    return Jwt.withTokenValue(value).header("alg", "none").subject("u-" + value)
      .claim("realm_access", Map.of("roles", roles)).build();
  }

  private static String bearer(String token) {
    return "Bearer " + token;
  }

  @Test
  @DisplayName("관리자는 기간 실행 수와 순위를 받는다")
  void adminGetsStats() throws Exception {
    given(backtestStatsService.stats(30)).willReturn(new BacktestStatsResponse(30, 3,
      List.of(new Ranked("AAPL", 2)), List.of(new Ranked("DCA", 2)), List.of(new ModeSymbol("DCA", "AAPL", 2))));

    mockMvc.perform(get(URL).param("days", "30").header(HttpHeaders.AUTHORIZATION, bearer(ADMIN)))
      .andExpect(status().isOk())
      .andExpect(jsonPath("$.days").value(30))
      .andExpect(jsonPath("$.runs").value(3))
      .andExpect(jsonPath("$.symbols[0].key").value("AAPL"))
      .andExpect(jsonPath("$.modes[0].count").value(2))
      .andExpect(jsonPath("$.modeSymbols[0].symbol").value("AAPL"));
  }

  @Test
  @DisplayName("기간을 비우면 90일")
  void defaultDays() throws Exception {
    given(backtestStatsService.stats(90)).willReturn(new BacktestStatsResponse(90, 0, List.of(), List.of(), List.of()));

    mockMvc.perform(get(URL).header(HttpHeaders.AUTHORIZATION, bearer(ADMIN)))
      .andExpect(status().isOk())
      .andExpect(jsonPath("$.days").value(90));
  }

  @Test
  @DisplayName("관리자가 아니면 403, 토큰이 없으면 401 이고 서비스까지 가지 않는다")
  void adminOnly() throws Exception {
    mockMvc.perform(get(URL).header(HttpHeaders.AUTHORIZATION, bearer(USER))).andExpect(status().isForbidden());
    mockMvc.perform(get(URL)).andExpect(status().isUnauthorized());

    verify(backtestStatsService, never()).stats(anyInt());
  }

  @ParameterizedTest
  @ValueSource(strings = {"0", "91"})
  @DisplayName("기간이 1 ~ 90 밖이면 400")
  void daysBounded(String days) throws Exception {
    mockMvc.perform(get(URL).param("days", days).header(HttpHeaders.AUTHORIZATION, bearer(ADMIN)))
      .andExpect(status().isBadRequest());

    verify(backtestStatsService, never()).stats(anyInt());
  }
}
