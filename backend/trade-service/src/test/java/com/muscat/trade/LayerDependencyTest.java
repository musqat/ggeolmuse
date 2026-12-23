package com.muscat.trade;

import static com.tngtech.archunit.base.DescribedPredicate.not;
import static com.tngtech.archunit.core.domain.JavaClass.Predicates.belongToAnyOf;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static org.assertj.core.api.Assertions.assertThat;

import com.muscat.trade.domain.service.support.TradeAccountSupport;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("계층 참조 규칙")
class LayerDependencyTest {

  private static final String BASE = "com.muscat.trade";
  private static final JavaClasses CLASSES = new ClassFileImporter()
    .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
    .importPackages(BASE);

  // Feign 예외를 아직 직접 보는 domain 클래스(고치면 빼고, 더하지 않음)
  private static final List<Class<?>> DOMAIN_USES_FEIGN = List.of(TradeAccountSupport.class);

  @Test
  @DisplayName("domain 은 infra 를 참조하지 않음")
  void domainDoesNotUseInfra() {
    noClasses().that().resideInAPackage(BASE + ".domain..")
      .should().dependOnClassesThat().resideInAPackage(BASE + ".infra..")
      .check(CLASSES);
  }

  @Test
  @DisplayName("domain 은 Feign 을 참조하지 않음(허용 목록 빼고)")
  void domainDoesNotUseFeign() {
    noClasses().that().resideInAPackage(BASE + ".domain..")
      .and(not(belongToAnyOf(DOMAIN_USES_FEIGN.toArray(Class<?>[]::new))))
      .should().dependOnClassesThat().resideInAnyPackage("feign..", "org.springframework.cloud.openfeign..")
      .check(CLASSES);
  }

  @Test
  @DisplayName("허용 목록의 클래스는 아직 Feign 을 참조함(고친 클래스가 목록에 남지 않게)")
  void allowListHoldsOnlyViolations() {
    DOMAIN_USES_FEIGN.forEach(type -> assertThat(CLASSES.get(type).getDirectDependenciesFromSelf())
      .as(type.getName())
      .anyMatch(dependency -> dependency.getTargetClass().getPackageName().startsWith("feign")));
  }

  @Test
  @DisplayName("common 은 domain · infra 를 참조하지 않음")
  void commonDoesNotUseDomainOrInfra() {
    noClasses().that().resideInAPackage(BASE + ".common..")
      .should().dependOnClassesThat().resideInAnyPackage(BASE + ".domain..", BASE + ".infra..")
      .check(CLASSES);
  }
}
