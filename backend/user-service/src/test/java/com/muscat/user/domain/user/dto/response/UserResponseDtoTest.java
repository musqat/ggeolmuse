package com.muscat.user.domain.user.dto.response;

import static org.assertj.core.api.Assertions.assertThat;

import com.muscat.user.common.enums.type.AuthType;
import com.muscat.user.common.enums.type.UserRole;
import com.muscat.user.domain.user.entity.User;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("사용자 응답 변환")
class UserResponseDtoTest {

  @Test
  @DisplayName("비밀번호가 있는 사용자만 hasPassword 가 참이다(탈퇴 · 비밀번호 변경 화면이 이 값으로 갈린다)")
  void from_HasPassword() {
    User local = User.builder().id(1L).email("user@example.com").nickname("투자자").role(UserRole.USER)
      .provider(AuthType.LOCAL).passwordHash("$2a$10$hash").emailVerified(true).build();
    User google = User.builder().id(2L).email("g@example.com").nickname("구글").role(UserRole.USER)
      .provider(AuthType.GOOGLE).build();

    UserResponseDto localDto = UserResponseDto.from(local);
    UserResponseDto googleDto = UserResponseDto.from(google);

    assertThat(localDto.hasPassword()).isTrue();
    assertThat(localDto.provider()).isEqualTo("LOCAL");
    assertThat(localDto.emailVerified()).isTrue();
    assertThat(googleDto.hasPassword()).isFalse();
    assertThat(googleDto.provider()).isEqualTo("GOOGLE");
  }
}
