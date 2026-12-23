package com.muscat.user;

import static org.assertj.core.api.Assertions.assertThat;

import com.muscat.user.domain.account.service.support.AccountLogger;
import org.jspecify.annotations.NullMarked;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("NullAway 가 보는 패키지")
class NullMarkedPackagesTest {

  @Test
  @DisplayName("거래 로그 · 원장 대조 패키지는 @NullMarked")
  void nullMarked() {
    assertThat(AccountLogger.class.getPackage().isAnnotationPresent(NullMarked.class)).isTrue();
  }
}
