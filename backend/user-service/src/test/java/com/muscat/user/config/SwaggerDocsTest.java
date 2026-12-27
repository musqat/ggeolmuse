package com.muscat.user.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.muscat.user.config.security.AuthUtil;
import com.muscat.user.domain.account.controller.AccountController;
import com.muscat.user.domain.account.controller.InternalAccountController;
import com.muscat.user.domain.account.service.AccountBalanceService;
import com.muscat.user.domain.account.service.AccountHistoryService;
import com.muscat.user.domain.account.service.AccountLedgerService;
import com.muscat.user.domain.account.service.AccountService;
import com.muscat.user.domain.user.controller.AdminUserController;
import com.muscat.user.domain.user.controller.AuthController;
import com.muscat.user.domain.user.controller.InternalUserController;
import com.muscat.user.domain.user.controller.RefreshTokenCookie;
import com.muscat.user.domain.user.controller.UserController;
import com.muscat.user.domain.user.service.AuthService;
import com.muscat.user.domain.user.service.UserAdminService;
import com.muscat.user.domain.user.service.UserEmailService;
import com.muscat.user.domain.user.service.UserService;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springdoc.core.configuration.SpringDocConfiguration;
import org.springdoc.core.configuration.SpringDocSecurityConfiguration;
import org.springdoc.core.properties.SpringDocConfigProperties;
import org.springdoc.webmvc.core.configuration.SpringDocWebMvcConfiguration;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@WebMvcTest
@AutoConfigureMockMvc(addFilters = false)
@ContextConfiguration(classes = {SwaggerConfig.class, AccountController.class, InternalAccountController.class,
  AdminUserController.class, AuthController.class, InternalUserController.class, UserController.class})
@ImportAutoConfiguration({SpringDocConfiguration.class, SpringDocConfigProperties.class,
  SpringDocSecurityConfiguration.class, SpringDocWebMvcConfiguration.class})
@MockitoBean(types = {AccountBalanceService.class, AccountHistoryService.class, AccountLedgerService.class,
  AccountService.class, AuthService.class, AuthUtil.class, AppProperties.class, RefreshTokenCookie.class,
  UserAdminService.class, UserEmailService.class, UserService.class})
@ActiveProfiles("test")
@DisplayName("Swagger 문서")
class SwaggerDocsTest {

  @Autowired
  private MockMvc mockMvc;

  @Test
  @DisplayName("모든 API 에 제목이 있고 로그인이 필요한 API 는 등록된 인증을 가리킨다")
  void everyApi_HasSummaryAndRegisteredSecurity() throws Exception {
    JsonNode docs = JsonMapper.shared().readTree(mockMvc.perform(get("/v3/api-docs"))
      .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray());
    List<String> schemes = List.copyOf(docs.path("components").path("securitySchemes").propertyNames());

    assertThat(docs.path("paths").propertyNames()).isNotEmpty();
    docs.path("paths").forEachEntry((path, methods) -> methods.forEachEntry((method, api) -> {
      assertThat(api.path("summary").asString("")).as("%s %s 제목", method, path).isNotBlank();
      api.path("security").forEach(security ->
        assertThat(schemes).as("%s %s 인증", method, path).containsAll(security.propertyNames()));
    }));
  }
}
