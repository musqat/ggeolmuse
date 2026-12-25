package com.muscat.user.domain.user.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.muscat.user.common.enums.response.UserResponse;
import com.muscat.user.common.enums.type.UserRole;
import com.muscat.user.common.exception.GlobalExceptionHandler;
import com.muscat.user.common.exception.UserException;
import com.muscat.user.config.security.AdminAccessConfig;
import com.muscat.user.config.security.AuthUtil;
import com.muscat.user.config.security.SecurityConfig;
import com.muscat.user.domain.account.entity.Account;
import com.muscat.user.domain.account.entity.DividendSettlement;
import com.muscat.user.domain.account.service.AccountLedgerService;
import com.muscat.user.domain.account.service.AccountService;
import com.muscat.user.domain.user.entity.User;
import com.muscat.user.domain.user.service.UserAdminService;
import com.muscat.user.domain.user.service.UserEmailService;
import com.muscat.user.domain.user.service.UserService;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

// 띄울 클래스를 직접 고름(AccountControllerTest 와 같은 이유, 관리자 경로는 실제 보안 설정이 admin 권한 요구)
@WebMvcTest(AdminUserController.class)
@ContextConfiguration(classes = {AdminUserController.class, SecurityConfig.class, GlobalExceptionHandler.class,
  AdminAccessConfig.class})
@ActiveProfiles("test")
@DisplayName("AdminUserController 요청 · 응답")
class AdminUserControllerTest {

  private static final long USER_ID = 5L;
  private static final String BASE = "/api/admin/users";

  @Autowired
  private MockMvc mockMvc;

  @MockitoBean
  private UserService userService;
  @MockitoBean
  private UserAdminService userAdminService;
  @MockitoBean
  private UserEmailService userEmailService;

  @MockitoBean
  private AccountService accountService;

  @MockitoBean
  private AccountLedgerService accountLedgerService;

  @MockitoBean
  private AuthUtil authUtil;

  // Keycloak realm 역할 admin 이 권한 admin 으로 바뀐 토큰
  private static RequestPostProcessor admin() {
    return jwt().jwt(j -> j.subject("kc-admin")).authorities(new SimpleGrantedAuthority("admin"));
  }

  private static MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder request, String body) {
    return request.with(admin()).contentType(MediaType.APPLICATION_JSON).content(body);
  }

  private static User user() {
    return User.builder().id(USER_ID).email("user@example.com").nickname("투자자").role(UserRole.USER)
      .enabled(true).emailVerified(true).build();
  }

  // 변경 응답에 user() 의 요약이 그대로 담겼는지 확인
  private static void expectSummary(ResultActions result) throws Exception {
    result.andExpect(status().isOk())
      .andExpect(jsonPath("$.userId").value(USER_ID))
      .andExpect(jsonPath("$.email").value("user@example.com"))
      .andExpect(jsonPath("$.username").value("투자자"))
      .andExpect(jsonPath("$.role").value("USER"))
      .andExpect(jsonPath("$.enabled").value(true))
      .andExpect(jsonPath("$.emailVerified").value(true));
  }

  @Test
  @DisplayName("토큰이 없으면 401, admin 권한이 없으면 403 이고 서비스까지 가지 않는다")
  void requiresAdminAuthority() throws Exception {
    mockMvc.perform(get(BASE + "/stats")).andExpect(status().isUnauthorized());
    mockMvc.perform(get(BASE + "/stats").with(jwt())).andExpect(status().isForbidden());

    verify(userAdminService, never()).countTotalUsers();
  }

  @Test
  @DisplayName("목록은 정렬 파라미터를 읽고, 없으면 가입일 내림차순이다")
  void getAllUsers_ParsesSort() throws Exception {
    given(userAdminService.getAllUsers(any())).willReturn(new PageImpl<>(List.of(user())));

    mockMvc.perform(get(BASE).param("page", "1").param("size", "10").param("sort", "email,asc").with(admin()))
      .andExpect(status().isOk())
      .andExpect(jsonPath("$.content[0].email").value("user@example.com"))
      .andExpect(jsonPath("$.content[0].username").value("투자자"));
    mockMvc.perform(get(BASE).with(admin())).andExpect(status().isOk());

    ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);
    verify(userAdminService, times(2)).getAllUsers(pageable.capture());
    assertThat(pageable.getAllValues().get(0).getPageNumber()).isEqualTo(1);
    assertThat(pageable.getAllValues().get(0).getPageSize()).isEqualTo(10);
    assertThat(pageable.getAllValues().get(0).getSort()).isEqualTo(Sort.by(Sort.Direction.ASC, "email"));
    assertThat(pageable.getAllValues().get(1).getSort()).isEqualTo(Sort.by(Sort.Direction.DESC, "createdAt"));
  }

  @ParameterizedTest(name = "page={0} size={1}")
  @CsvSource({"0, 10000", "0, 101", "0, 0", "-1, 20"})
  @DisplayName("목록 크기가 1 ~ 100 밖이거나 페이지가 음수면 400 이고 서비스까지 가지 않는다")
  void getAllUsers_OutOfRange(String page, String size) throws Exception {
    mockMvc.perform(get(BASE).param("page", page).param("size", size).with(admin()))
      .andExpect(status().isBadRequest())
      .andExpect(jsonPath("$.errorCode").value("INVALID_PARAMETER"));

    verify(userAdminService, never()).getAllUsers(any());
  }

  @ParameterizedTest(name = "page={0} size={1}")
  @CsvSource({"0, 10000", "0, 501", "0, 0", "-1, 500"})
  @DisplayName("배당 정산 크기가 1 ~ 500 밖이거나 페이지가 음수면 400 이고 서비스까지 가지 않는다")
  void getDividendSettlements_OutOfRange(String page, String size) throws Exception {
    mockMvc.perform(get(BASE + "/dividend-settlements").param("page", page).param("size", size).with(admin()))
      .andExpect(status().isBadRequest())
      .andExpect(jsonPath("$.errorCode").value("INVALID_PARAMETER"));

    verify(accountLedgerService, never()).getDividendSettlements(anyInt(), anyInt());
  }

  @Test
  @DisplayName("상세는 사용자와 계좌 잔액을 같이 돌려준다")
  void getUser_WithAccounts() throws Exception {
    given(userAdminService.findById(USER_ID)).willReturn(user());
    given(accountService.findAccountsByUserId(USER_ID)).willReturn(List.of(Account.builder().id(3L).accountName("연습")
      .balanceKrw(new BigDecimal("50000")).balanceUsd(new BigDecimal("12.50")).build()));

    mockMvc.perform(get(BASE + "/" + USER_ID).with(admin()))
      .andExpect(status().isOk())
      .andExpect(jsonPath("$.email").value("user@example.com"))
      .andExpect(jsonPath("$.accounts[0].accountId").value(3))
      .andExpect(jsonPath("$.accounts[0].balanceUsd").value(12.50));
  }

  @Test
  @DisplayName("역할 · 활성 · 닉네임 · 이메일 인증 변경은 바뀐 사용자를 돌려준다")
  void updates_ReturnUpdatedUser() throws Exception {
    given(userAdminService.updateUserRole(USER_ID, UserRole.ADMIN, "kc-admin")).willReturn(user());
    given(userAdminService.updateUserEnabled(USER_ID, false, "kc-admin")).willReturn(user());
    given(userAdminService.adminUpdateNickname(USER_ID, "새이름")).willReturn(user());
    given(userEmailService.adminVerifyEmail(USER_ID)).willReturn(user());

    expectSummary(mockMvc.perform(json(patch(BASE + "/" + USER_ID + "/role"), """
      {"role":"ADMIN"}
      """)));
    expectSummary(mockMvc.perform(json(patch(BASE + "/" + USER_ID + "/enabled"), """
      {"enabled":false}
      """)));
    expectSummary(mockMvc.perform(json(patch(BASE + "/" + USER_ID + "/nickname"), """
      {"nickname":"새이름"}
      """)));
    expectSummary(mockMvc.perform(patch(BASE + "/" + USER_ID + "/verify-email").with(admin())));

    verify(userAdminService).updateUserRole(USER_ID, UserRole.ADMIN, "kc-admin");
    verify(userAdminService).updateUserEnabled(USER_ID, false, "kc-admin");
    verify(userAdminService).adminUpdateNickname(USER_ID, "새이름");
    verify(userEmailService).adminVerifyEmail(USER_ID);
  }

  @Test
  @DisplayName("비밀번호 변경 · 강제 탈퇴는 경로의 사용자로 부른다")
  void passwordAndDelete() throws Exception {
    mockMvc.perform(json(patch(BASE + "/" + USER_ID + "/password"), """
        {"newPassword":"N3w-pass!"}
        """))
      .andExpect(status().isOk());
    mockMvc.perform(delete(BASE + "/" + USER_ID).with(admin())).andExpect(status().isOk());

    verify(userService).adminUpdatePassword(USER_ID, "N3w-pass!");
    verify(userService).adminDeleteUser(USER_ID, "kc-admin");
  }

  @Test
  @DisplayName("활성 변경 본문에 값이 없으면 400 이고 계정 상태를 바꾸지 않는다")
  void updateEnabled_WithoutValue_BadRequest() throws Exception {
    mockMvc.perform(json(patch(BASE + "/" + USER_ID + "/enabled"), "{}")).andExpect(status().isBadRequest());
    mockMvc.perform(json(patch(BASE + "/" + USER_ID + "/enabled"), """
        {"enabled":null}
        """))
      .andExpect(status().isBadRequest());

    verify(userAdminService, never()).updateUserEnabled(anyLong(), anyBoolean(), any());
  }

  @Test
  @DisplayName("관리자 닉네임 변경이 규칙에 안 맞거나 비어 있으면 400 이고 바꾸지 않는다")
  void updateNickname_BreaksRule_BadRequest() throws Exception {
    mockMvc.perform(json(patch(BASE + "/" + USER_ID + "/nickname"), """
        {"nickname":"가 나"}
        """))
      .andExpect(status().isBadRequest());
    mockMvc.perform(json(patch(BASE + "/" + USER_ID + "/nickname"), "{}")).andExpect(status().isBadRequest());

    verify(userAdminService, never()).adminUpdateNickname(anyLong(), any());
  }

  @Test
  @DisplayName("관리자 비밀번호 변경이 규칙에 안 맞거나 비어 있으면 400 이고 바꾸지 않는다")
  void updatePassword_BreaksRule_BadRequest() throws Exception {
    mockMvc.perform(json(patch(BASE + "/" + USER_ID + "/password"), """
        {"newPassword":"short"}
        """))
      .andExpect(status().isBadRequest());
    mockMvc.perform(json(patch(BASE + "/" + USER_ID + "/password"), "{}")).andExpect(status().isBadRequest());

    verify(userService, never()).adminUpdatePassword(anyLong(), any());
  }

  @Test
  @DisplayName("통계의 비활성 수는 전체 − 활성이다")
  void stats_InactiveIsTotalMinusActive() throws Exception {
    given(userAdminService.countTotalUsers()).willReturn(10L);
    given(userAdminService.countActiveUsers()).willReturn(7L);
    given(userAdminService.countAdminUsers()).willReturn(1L);

    mockMvc.perform(get(BASE + "/stats").with(admin()))
      .andExpect(status().isOk())
      .andExpect(jsonPath("$.totalUsers").value(10))
      .andExpect(jsonPath("$.inactiveUsers").value(3))
      .andExpect(jsonPath("$.adminUsers").value(1));

    verify(userService, never()).adminDeleteUser(anyLong(), any());
  }

  @Test
  @DisplayName("배당 정산 한 쪽의 응답은 dividend-settlements.json 과 같다")
  void getDividendSettlements() throws Exception {
    given(accountLedgerService.getDividendSettlements(1, 2)).willReturn(new PageImpl<>(List.of(DividendSettlement.of(
      20L, "AAPL", LocalDate.of(2024, 2, 9), new BigDecimal("2.03"), LocalDateTime.of(2026, 10, 18, 9, 0))),
      PageRequest.of(1, 2), 3));

    mockMvc.perform(get(BASE + "/dividend-settlements").param("page", "1").param("size", "2").with(admin()))
      .andExpect(status().isOk())
      .andExpect(content().json(Files.readString(Path.of("..", "contracts", "user-internal", "dividend-settlements.json")),
        JsonCompareMode.STRICT));
  }

  @Test
  @DisplayName("정지된 관리자는 토큰이 유효해도 관리자 API 를 쓰지 못한다")
  void disabledAdmin_Forbidden() throws Exception {
    willThrow(new UserException(UserResponse.ACCOUNT_DISABLED)).given(authUtil).requireAdminId(any(Jwt.class));

    mockMvc.perform(get(BASE + "/stats").with(admin())).andExpect(status().isForbidden());

    verify(userAdminService, never()).countTotalUsers();
  }

  @Test
  @DisplayName("관리자에서 내린 사용자는 토큰에 admin 권한이 남아 있어도 403 ADMIN_ROLE_REQUIRED 이다")
  void demotedAdmin_Forbidden() throws Exception {
    willThrow(new UserException(UserResponse.ADMIN_ROLE_REQUIRED)).given(authUtil).requireAdminId(any(Jwt.class));

    mockMvc.perform(patch(BASE + "/" + USER_ID + "/role").with(admin()).contentType(MediaType.APPLICATION_JSON)
        .content("{\"role\":\"ADMIN\"}"))
      .andExpect(status().isForbidden())
      .andExpect(jsonPath("$.errorCode").value("ADMIN_ROLE_REQUIRED"));

    verify(userAdminService, never()).updateUserRole(anyLong(), any(), any());
  }

  @Test
  @DisplayName("역할 없이 바꾸려 하면 400 이고 역할 변경을 부르지 않는다")
  void updateRole_WithoutRole_BadRequest() throws Exception {
    mockMvc.perform(json(patch(BASE + "/" + USER_ID + "/role"), "{}")).andExpect(status().isBadRequest());

    verify(userAdminService, never()).updateUserRole(anyLong(), any(), any());
  }

  @Test
  @DisplayName("자기 역할을 바꾸려 하면 400 이다")
  void updateRole_Self_BadRequest() throws Exception {
    willThrow(new UserException(UserResponse.CANNOT_CHANGE_OWN_ROLE))
      .given(userAdminService).updateUserRole(USER_ID, UserRole.USER, "kc-admin");

    mockMvc.perform(json(patch(BASE + "/" + USER_ID + "/role"), """
        {"role":"USER"}
        """))
      .andExpect(status().isBadRequest());
  }
}
