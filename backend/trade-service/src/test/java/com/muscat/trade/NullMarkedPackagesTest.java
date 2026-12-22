package com.muscat.trade;

import static org.assertj.core.api.Assertions.assertThat;

import com.muscat.trade.common.util.SlippagePricing;
import com.muscat.trade.domain.service.support.HoldingsCalculator;
import java.util.stream.Stream;
import org.jspecify.annotations.NullMarked;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

@DisplayName("NullAway 가 보는 패키지")
class NullMarkedPackagesTest {

  static Stream<Class<?>> checkedPackages() {
    return Stream.of(HoldingsCalculator.class, SlippagePricing.class);
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("checkedPackages")
  @DisplayName("보유 · 손익 · 수수료 계산과 체결가 패키지는 @NullMarked")
  void nullMarked(Class<?> member) {
    assertThat(member.getPackage().isAnnotationPresent(NullMarked.class)).as(member.getPackageName()).isTrue();
  }
}
