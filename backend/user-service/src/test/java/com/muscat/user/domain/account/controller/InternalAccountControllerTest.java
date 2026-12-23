package com.muscat.user.domain.account.controller;

import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.muscat.commonlib.security.ServiceSecurity;
import com.muscat.user.common.enums.response.AccountResponse;
import com.muscat.user.common.exception.AccountException;
import com.muscat.user.common.exception.GlobalExceptionHandler;
import com.muscat.user.config.security.AuthUtil;
import com.muscat.user.config.security.SecurityConfig;
import com.muscat.user.domain.account.dto.response.ExchangeRecordDto;
import com.muscat.user.domain.account.dto.response.OrderBalanceDto;
import com.muscat.user.domain.account.service.AccountBalanceService;
import com.muscat.user.domain.account.service.AccountHistoryService;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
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

@WebMvcTest(InternalAccountController.class)
@ContextConfiguration(classes = {InternalAccountController.class, GlobalExceptionHandler.class, SecurityConfig.class})
@ActiveProfiles("test")
@DisplayName("InternalAccountController 요청 · 응답")
class InternalAccountControllerTest {

  private static final long USER_ID = 7L;
  private static final String KEYCLOAK_ID = "kc-7";
  private static final String EXCHANGES = "/api/internal/accounts/exchanges";
  private static final String BALANCE = "/api/internal/accounts/3/balance";
  private static final RequestPostProcessor SERVICE =
    jwt().jwt(j -> j.claim("azp", ServiceSecurity.TRADE_CALLER))
      .authorities(new SimpleGrantedAuthority(ServiceSecurity.SERVICE_ROLE));

  @Autowired
  private MockMvc mockMvc;

  @MockitoBean
  private AccountHistoryService accountHistoryService;

  @MockitoBean
  private AccountBalanceService accountBalanceService;

  @MockitoBean
  private AuthUtil authUtil;

  @BeforeEach
  void setUp() {
    given(authUtil.requireUserId(KEYCLOAK_ID)).willReturn(USER_ID);
  }

  @Test
  @DisplayName("토큰이 없으면 401, 서비스 역할이 없는 사용자 토큰은 403 이고 서비스까지 가지 않는다")
  void withoutServiceToken_Rejected() throws Exception {
    mockMvc.perform(get(EXCHANGES).param("keycloakId", KEYCLOAK_ID)).andExpect(status().isUnauthorized());
    mockMvc.perform(get(EXCHANGES).param("keycloakId", KEYCLOAK_ID).with(jwt().jwt(j -> j.subject(KEYCLOAK_ID))))
      .andExpect(status().isForbidden());

    verify(accountHistoryService, never()).getExchangeRecords(anyLong());
  }

  @Test
  @DisplayName("환전 기록은 trade 호출자만 받는다")
  void otherCallers_Forbidden() throws Exception {
    mockMvc.perform(get(EXCHANGES).param("keycloakId", KEYCLOAK_ID)
        .with(jwt().jwt(j -> j.claim("azp", ServiceSecurity.BACKTEST_CALLER))
          .authorities(new SimpleGrantedAuthority(ServiceSecurity.SERVICE_ROLE))))
      .andExpect(status().isForbidden());

    verify(accountHistoryService, never()).getExchangeRecords(anyLong());
  }

  @Test
  @DisplayName("사용자 Keycloak ID 가 없으면 400 이고 서비스까지 가지 않는다")
  void missingKeycloakId_BadRequest() throws Exception {
    mockMvc.perform(get(EXCHANGES).with(SERVICE)).andExpect(status().isBadRequest());

    verify(accountHistoryService, never()).getExchangeRecords(anyLong());
  }

  @Test
  @DisplayName("환전 기록은 받은 Keycloak ID 의 사용자로 찾아 계좌 · 시각 · 통화 · 금액 · 환율 칸으로 돌려준다")
  void exchanges_OfGivenUser() throws Exception {
    given(accountHistoryService.getExchangeRecords(USER_ID)).willReturn(List.of(
      new ExchangeRecordDto(3L, LocalDateTime.of(2024, 9, 2, 10, 15, 30), "KRW", "USD",
        new BigDecimal("1300000.00"), new BigDecimal("1000.00"), new BigDecimal("1300.000000")),
      new ExchangeRecordDto(4L, LocalDateTime.of(2024, 10, 1, 9, 0, 5), "USD", "KRW",
        new BigDecimal("300.00"), new BigDecimal("405000.00"), new BigDecimal("1350.000000"))));

    mockMvc.perform(get(EXCHANGES).param("keycloakId", KEYCLOAK_ID).with(SERVICE))
      .andExpect(status().isOk())
      .andExpect(content().json("""
        [{"accountId":3,"exchangedAt":"2024-09-02T10:15:30","fromCurrency":"KRW","toCurrency":"USD",
          "originalAmount":1300000.00,"exchangedAmount":1000.00,"exchangeRate":1300.000000},
         {"accountId":4,"exchangedAt":"2024-10-01T09:00:05","fromCurrency":"USD","toCurrency":"KRW",
          "originalAmount":300.00,"exchangedAmount":405000.00,"exchangeRate":1350.000000}]
        """, JsonCompareMode.STRICT));
  }

  @Test
  @DisplayName("환전 시각은 초까지만 돌려준다")
  void exchanges_ExchangedAtToSeconds() throws Exception {
    given(accountHistoryService.getExchangeRecords(USER_ID)).willReturn(List.of(
      new ExchangeRecordDto(3L, LocalDateTime.of(2024, 9, 2, 10, 15, 30, 123_456_000), "KRW", "USD",
        new BigDecimal("1300000.00"), new BigDecimal("1000.00"), new BigDecimal("1300.000000"))));

    mockMvc.perform(get(EXCHANGES).param("keycloakId", KEYCLOAK_ID).with(SERVICE))
      .andExpect(status().isOk())
      .andExpect(jsonPath("$[0].exchangedAt").value("2024-09-02T10:15:30"));
  }

  @Test
  @DisplayName("주문용 잔액은 서비스 토큰을 가진 trade 호출자만 받는다")
  void balance_OnlyTradeCaller() throws Exception {
    mockMvc.perform(get(BALANCE).param("keycloakId", KEYCLOAK_ID)).andExpect(status().isUnauthorized());
    mockMvc.perform(get(BALANCE).param("keycloakId", KEYCLOAK_ID).with(jwt().jwt(j -> j.subject(KEYCLOAK_ID))))
      .andExpect(status().isForbidden());
    mockMvc.perform(get(BALANCE).param("keycloakId", KEYCLOAK_ID)
        .with(jwt().jwt(j -> j.claim("azp", ServiceSecurity.BACKTEST_CALLER))
          .authorities(new SimpleGrantedAuthority(ServiceSecurity.SERVICE_ROLE))))
      .andExpect(status().isForbidden());

    verify(accountBalanceService, never()).getOrderBalance(anyLong(), anyLong());
  }

  @Test
  @DisplayName("주문용 잔액은 받은 Keycloak ID 의 사용자 계좌에서 달러 잔액 · 수수료율 · 슬리피지율만 돌려준다")
  void balance_OfGivenUser() throws Exception {
    given(accountBalanceService.getOrderBalance(3L, USER_ID)).willReturn(
      new OrderBalanceDto(new BigDecimal("1234.56"), new BigDecimal("0.001000"), new BigDecimal("0.000500")));

    mockMvc.perform(get(BALANCE).param("keycloakId", KEYCLOAK_ID).with(SERVICE))
      .andExpect(status().isOk())
      .andExpect(content().json("""
        {"balanceUsd":1234.56,"commissionRate":0.001000,"slippageRate":0.000500}
        """, JsonCompareMode.STRICT));
  }

  @Test
  @DisplayName("그 사용자의 계좌가 아니거나 없는 계좌면 404")
  void balance_NotOwned_NotFound() throws Exception {
    given(accountBalanceService.getOrderBalance(3L, USER_ID))
      .willThrow(new AccountException(AccountResponse.ACCOUNT_NOT_FOUND));

    mockMvc.perform(get(BALANCE).param("keycloakId", KEYCLOAK_ID).with(SERVICE)).andExpect(status().isNotFound());
  }

  @Test
  @DisplayName("사용자 Keycloak ID 가 없으면 잔액도 400")
  void balance_MissingKeycloakId_BadRequest() throws Exception {
    mockMvc.perform(get(BALANCE).with(SERVICE)).andExpect(status().isBadRequest());

    verify(accountBalanceService, never()).getOrderBalance(anyLong(), anyLong());
  }

  @Test
  @DisplayName("환전 기록이 없으면 빈 배열")
  void exchanges_Empty() throws Exception {
    given(accountHistoryService.getExchangeRecords(USER_ID)).willReturn(List.of());

    mockMvc.perform(get(EXCHANGES).param("keycloakId", KEYCLOAK_ID).with(SERVICE))
      .andExpect(status().isOk())
      .andExpect(content().json("[]", JsonCompareMode.STRICT));
  }
}
