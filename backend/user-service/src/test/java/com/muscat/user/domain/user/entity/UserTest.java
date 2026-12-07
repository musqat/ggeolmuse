package com.muscat.user.domain.user.entity;

import static org.assertj.core.api.Assertions.assertThat;

import com.muscat.user.common.enums.type.AuthType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("사용자 엔티티 생성")
class UserTest {

  @Test
  @DisplayName("로컬 가입 사용자는 LOCAL · 이메일 미인증으로 만든다")
  void createLocal() {
    User user = User.createLocal("user@example.com", "투자자", "kc-1");

    assertThat(user.getEmail()).isEqualTo("user@example.com");
    assertThat(user.getNickname()).isEqualTo("투자자");
    assertThat(user.getKeycloakId()).isEqualTo("kc-1");
    assertThat(user.getProvider()).isEqualTo(AuthType.LOCAL);
    assertThat(user.isEmailVerified()).isFalse();
  }
}
