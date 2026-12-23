package com.muscat.marketdata;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("계층 참조 규칙")
class LayerDependencyTest {

  private static final String BASE = "com.muscat.marketdata";
  private static final JavaClasses CLASSES = new ClassFileImporter()
    .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
    .importPackages(BASE);

  @Test
  @DisplayName("domain 은 infra 를 참조하지 않음")
  void domainDoesNotUseInfra() {
    noClasses().that().resideInAPackage(BASE + ".domain..")
      .should().dependOnClassesThat().resideInAPackage(BASE + ".infra..")
      .check(CLASSES);
  }

  @Test
  @DisplayName("domain 은 Feign 을 참조하지 않음")
  void domainDoesNotUseFeign() {
    noClasses().that().resideInAPackage(BASE + ".domain..")
      .should().dependOnClassesThat().resideInAnyPackage("feign..", "org.springframework.cloud.openfeign..")
      .check(CLASSES);
  }

  @Test
  @DisplayName("common 은 domain · infra 를 참조하지 않음")
  void commonDoesNotUseDomainOrInfra() {
    noClasses().that().resideInAPackage(BASE + ".common..")
      .should().dependOnClassesThat().resideInAnyPackage(BASE + ".domain..", BASE + ".infra..")
      .check(CLASSES);
  }
}
