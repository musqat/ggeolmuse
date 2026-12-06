package com.muscat.marketdata;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noMethods;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import jakarta.persistence.Entity;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("엔티티 상태 변경")
class EntityEncapsulationTest {

  private static final JavaClasses CLASSES = new ClassFileImporter()
    .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
    .importPackages("com.muscat.marketdata");

  @Test
  @DisplayName("엔티티는 공개 setter 를 두지 않고 상태를 의도 메서드로만 바꾼다")
  void noPublicSetters() {
    noMethods().that().areDeclaredInClassesThat().areAnnotatedWith(Entity.class)
      .and().arePublic()
      .should().haveNameMatching("set[A-Z].*")
      .check(CLASSES);
  }
}
