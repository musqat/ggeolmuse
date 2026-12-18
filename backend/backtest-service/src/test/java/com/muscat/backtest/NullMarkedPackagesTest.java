package com.muscat.backtest;

import static org.assertj.core.api.Assertions.assertThat;

import com.muscat.backtest.common.util.PriceLookup;
import com.muscat.backtest.domain.calculation.PerformanceCalculator;
import com.muscat.backtest.domain.port.MarketDataPort;
import com.muscat.backtest.domain.service.support.BacktestHistoryRecorder;
import com.muscat.backtest.domain.validation.BacktestRequestValidator;
import java.util.stream.Stream;
import org.jspecify.annotations.NullMarked;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

@DisplayName("NullAway 가 보는 패키지")
class NullMarkedPackagesTest {

  static Stream<Class<?>> checkedPackages() {
    return Stream.of(PerformanceCalculator.class, PriceLookup.class, MarketDataPort.class,
      BacktestHistoryRecorder.class, BacktestRequestValidator.class);
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("checkedPackages")
  @DisplayName("계산 · 유틸 · 포트 · 서비스 보조 · 검증 패키지는 @NullMarked")
  void nullMarked(Class<?> member) {
    assertThat(member.getPackage().isAnnotationPresent(NullMarked.class)).as(member.getPackageName()).isTrue();
  }
}
