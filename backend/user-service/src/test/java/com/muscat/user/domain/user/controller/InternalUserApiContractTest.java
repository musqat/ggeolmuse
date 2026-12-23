package com.muscat.user.domain.user.controller;

import static org.mockito.BDDMockito.given;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.muscat.commonlib.security.ServiceSecurity;
import com.muscat.user.common.exception.GlobalExceptionHandler;
import com.muscat.user.config.security.AuthUtil;
import com.muscat.user.config.security.SecurityConfig;
import com.muscat.user.domain.account.controller.InternalAccountController;
import com.muscat.user.domain.account.dto.response.ExchangeRecordDto;
import com.muscat.user.domain.account.dto.response.OrderBalanceDto;
import com.muscat.user.domain.account.service.AccountBalanceService;
import com.muscat.user.domain.account.service.AccountHistoryService;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

// 내부 API 응답이 backend/contracts/user-internal 의 고정 파일과 칸 · 값까지 같은지(부르는 쪽 테스트가 같은 파일을 읽음)
@WebMvcTest({InternalUserController.class, InternalAccountController.class})
@ContextConfiguration(classes = {InternalUserController.class, InternalAccountController.class, GlobalExceptionHandler.class,
  SecurityConfig.class})
@ActiveProfiles("test")
@DisplayName("user 내부 API 계약(주는 쪽)")
class InternalUserApiContractTest {

  private static final Path CONTRACTS = Path.of("..", "contracts", "user-internal");
  private static final RequestPostProcessor TRADE = jwt().jwt(j -> j.claim("azp", ServiceSecurity.TRADE_CALLER))
    .authorities(new SimpleGrantedAuthority(ServiceSecurity.SERVICE_ROLE));

  @Autowired
  private MockMvc mockMvc;

  @MockitoBean
  private AuthUtil authUtil;

  @MockitoBean
  private AccountHistoryService accountHistoryService;

  @MockitoBean
  private AccountBalanceService accountBalanceService;

  private static String contract(String file) throws Exception {
    return Files.readString(CONTRACTS.resolve(file));
  }

  @Test
  @DisplayName("관리자 역할 응답은 admin-role.json 과 같다")
  void adminRole() throws Exception {
    given(authUtil.isActiveAdmin("kc-1")).willReturn(true);

    mockMvc.perform(get("/api/internal/users/admin-role").param("keycloakId", "kc-1").with(TRADE))
      .andExpect(status().isOk())
      .andExpect(content().json(contract("admin-role.json"), JsonCompareMode.STRICT));
  }

  @Test
  @DisplayName("환전 기록 응답은 exchanges.json 과 같다")
  void exchanges() throws Exception {
    given(authUtil.requireUserId("kc-1")).willReturn(7L);
    given(accountHistoryService.getExchangeRecords(7L)).willReturn(List.of(new ExchangeRecordDto(3L,
      LocalDateTime.of(2024, 9, 2, 10, 15, 30), "KRW", "USD", new BigDecimal("1300000.00"), new BigDecimal("1000.00"),
      new BigDecimal("1300.000000"))));

    mockMvc.perform(get("/api/internal/accounts/exchanges").param("keycloakId", "kc-1").with(TRADE))
      .andExpect(status().isOk())
      .andExpect(content().json(contract("exchanges.json"), JsonCompareMode.STRICT));
  }

  @Test
  @DisplayName("주문용 잔액 응답은 balance.json 과 같다")
  void balance() throws Exception {
    given(authUtil.requireUserId("kc-1")).willReturn(7L);
    given(accountBalanceService.getOrderBalance(3L, 7L)).willReturn(new OrderBalanceDto(new BigDecimal("1234.56"),
      new BigDecimal("0.001000"), new BigDecimal("0.000500")));

    mockMvc.perform(get("/api/internal/accounts/3/balance").param("keycloakId", "kc-1").with(TRADE))
      .andExpect(status().isOk())
      .andExpect(content().json(contract("balance.json"), JsonCompareMode.STRICT));
  }
}
