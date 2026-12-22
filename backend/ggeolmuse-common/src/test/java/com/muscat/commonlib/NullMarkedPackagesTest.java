package com.muscat.commonlib;

import static org.assertj.core.api.Assertions.assertThat;

import com.muscat.commonlib.exception.BusinessException;
import com.muscat.commonlib.filter.AdminAuditFilter;
import com.muscat.commonlib.idempotency.IdempotencyKey;
import com.muscat.commonlib.logging.StructuredLogger;
import com.muscat.commonlib.security.ServiceTokenProvider;
import com.muscat.commonlib.util.Amounts;
import java.util.stream.Stream;
import org.jspecify.annotations.NullMarked;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

@DisplayName("NullAway 가 보는 공용 패키지")
class NullMarkedPackagesTest {

  static Stream<Class<?>> checkedPackages() {
    return Stream.of(Amounts.class, BusinessException.class, IdempotencyKey.class, ServiceTokenProvider.class,
      AdminAuditFilter.class, StructuredLogger.class);
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("checkedPackages")
  @DisplayName("계산 · 예외 · 중복 요청 키 · 보안 · 필터 · 로그 패키지는 @NullMarked")
  void nullMarked(Class<?> member) {
    assertThat(member.getPackage().isAnnotationPresent(NullMarked.class)).as(member.getPackageName()).isTrue();
  }
}
