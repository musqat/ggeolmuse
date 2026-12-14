package com.muscat.marketdata;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.domain.JavaMethodCall;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import java.time.Clock;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("지금 시각은 주입한 Clock 으로")
class ClockUsageTest {

  private static final JavaClasses CLASSES = new ClassFileImporter()
    .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
    .importPackages("com.muscat.marketdata");

  // java.time 의 now() · now(ZoneId) 처럼 시스템 시계를 바로 읽는 호출(now(Clock) 은 제외)
  private static final DescribedPredicate<JavaMethodCall> SYSTEM_NOW = DescribedPredicate.describe(
    "java.time 의 now() 를 Clock 없이 부름", call -> call.getTarget().getName().equals("now")
      && call.getTarget().getOwner().getPackageName().equals("java.time")
      && call.getTarget().getRawParameterTypes().stream().noneMatch(type -> type.isEquivalentTo(Clock.class)));

  @Test
  @DisplayName("java.time 의 now() 를 Clock 없이 부르지 않음")
  void nowReadsInjectedClock() {
    noClasses().should().callMethodWhere(SYSTEM_NOW).check(CLASSES);
  }
}
