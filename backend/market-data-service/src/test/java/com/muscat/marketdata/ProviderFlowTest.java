package com.muscat.marketdata;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noMethods;

import com.muscat.marketdata.domain.service.CandleUpdateService;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;

@DisplayName("공급원별 패키지")
class ProviderFlowTest {

  private static final String BASE = "com.muscat.marketdata";
  private static final String[] PROVIDERS = {BASE + ".datasource.yf..", BASE + ".datasource.alphavantage.."};
  private static final JavaClasses CLASSES = new ClassFileImporter()
    .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
    .importPackages(BASE);

  @Test
  @DisplayName("공급원 패키지에는 스케줄 · 기동 시 수집이 없다")
  void providersHaveNoSchedules() {
    noMethods().that().areDeclaredInClassesThat().resideInAnyPackage(PROVIDERS)
      .should().beAnnotatedWith(Scheduled.class)
      .orShould().beAnnotatedWith(EventListener.class)
      .check(CLASSES);
  }

  @Test
  @DisplayName("일봉 · 배당 저장 흐름은 공급원 패키지 밖에 하나")
  void candleUpdateIsNotPerProvider() {
    noClasses().that().resideInAnyPackage(PROVIDERS)
      .should().implement(CandleUpdateService.class)
      .check(CLASSES);
  }

  @Test
  @DisplayName("공급원 패키지는 이벤트 발행 · 리포지토리를 직접 쓰지 않는다")
  void providersOnlyFetch() {
    noClasses().that().resideInAnyPackage(PROVIDERS)
      .should().dependOnClassesThat().resideInAnyPackage(
        BASE + ".domain.port..", BASE + ".domain.repository..", BASE + ".infra.kafka..")
      .check(CLASSES);
  }
}
