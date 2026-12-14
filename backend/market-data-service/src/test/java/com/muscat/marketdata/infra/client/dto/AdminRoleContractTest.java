package com.muscat.marketdata.infra.client.dto;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

// user 관리자 역할 고정 파일(backend/contracts/user-internal/admin-role.json)을 이 서비스의 AdminRoleDto 로 읽음
@DisplayName("user 관리자 역할 계약(market-data)")
class AdminRoleContractTest {

  // 모르는 칸은 넘기는 Feign 응답 변환과 같게
  private final ObjectMapper mapper = JsonMapper.builder().disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).build();

  @Test
  @DisplayName("관리자 여부를 읽는다")
  void readsAdmin() throws Exception {
    AdminRoleDto role = mapper.readValue(Files.readString(Path.of("..", "contracts", "user-internal", "admin-role.json")),
      AdminRoleDto.class);

    assertThat(role.admin()).isTrue();
  }
}
