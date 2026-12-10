package com.muscat.trade.api.controller;

import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.muscat.commonlib.filter.AdminAuditFilter;
import com.muscat.trade.common.exception.GlobalExceptionHandler;
import com.muscat.trade.config.security.AdminAccessConfig;
import com.muscat.trade.config.security.SecurityConfig;
import com.muscat.trade.domain.dto.response.TradeAdminStatsResponse;
import com.muscat.trade.domain.dto.response.TradeAdminStatsResponse.Ranked;
import com.muscat.trade.domain.service.TradeAdminStatsService;
import com.muscat.trade.infra.client.UserServiceClient;
import com.muscat.trade.infra.client.dto.AdminRoleDto;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

@WebMvcTest(TradeStatsAdminController.class)
@ContextConfiguration(classes = {TradeStatsAdminController.class, SecurityConfig.class, AdminAuditFilter.class,
  AdminAccessConfig.class, GlobalExceptionHandler.class})
@ActiveProfiles("test")
@DisplayName("거래 통계 관리자 경로")
class TradeStatsAdminControllerTest {

  private static final String URL = "/api/admin/trade/stats";

  @Autowired
  private MockMvc mockMvc;

  @MockitoBean
  private TradeAdminStatsService tradeAdminStatsService;

  @MockitoBean
  private UserServiceClient userServiceClient;

  @BeforeEach
  void activeAdmin() {
    given(userServiceClient.getAdminRole(anyString())).willReturn(new AdminRoleDto(true));
  }

  private static RequestPostProcessor admin() {
    return jwt().authorities(new SimpleGrantedAuthority("admin"));
  }

  @Test
  @DisplayName("관리자는 기간 체결 수와 많이 거래한 종목을 받는다")
  void adminGetsStats() throws Exception {
    given(tradeAdminStatsService.stats(7)).willReturn(new TradeAdminStatsResponse(7, 5,
      List.of(new Ranked("AAPL", 3), new Ranked("TSLA", 2))));

    mockMvc.perform(get(URL).param("days", "7").with(admin()))
      .andExpect(status().isOk())
      .andExpect(jsonPath("$.days").value(7))
      .andExpect(jsonPath("$.trades").value(5))
      .andExpect(jsonPath("$.symbols[0].key").value("AAPL"))
      .andExpect(jsonPath("$.symbols[1].count").value(2));
  }

  @Test
  @DisplayName("기간을 비우면 90일")
  void defaultDays() throws Exception {
    given(tradeAdminStatsService.stats(90)).willReturn(new TradeAdminStatsResponse(90, 0, List.of()));

    mockMvc.perform(get(URL).with(admin())).andExpect(status().isOk()).andExpect(jsonPath("$.days").value(90));
  }

  @Test
  @DisplayName("토큰이 없으면 401, admin 권한이 없으면 403, 서비스 호출 없음")
  void adminOnly() throws Exception {
    mockMvc.perform(get(URL)).andExpect(status().isUnauthorized());
    mockMvc.perform(get(URL).with(jwt())).andExpect(status().isForbidden());

    verify(tradeAdminStatsService, never()).stats(anyInt());
  }

  @ParameterizedTest
  @ValueSource(strings = {"0", "91"})
  @DisplayName("기간이 1 ~ 90 밖이면 400")
  void daysBounded(String days) throws Exception {
    mockMvc.perform(get(URL).param("days", days).with(admin())).andExpect(status().isBadRequest());

    verify(tradeAdminStatsService, never()).stats(anyInt());
  }
}
