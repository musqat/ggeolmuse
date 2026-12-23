package com.muscat.user;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static org.assertj.core.api.Assertions.assertThat;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import jakarta.persistence.Entity;
import java.lang.reflect.Method;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.web.bind.annotation.RestController;

@DisplayName("컨트롤러 경계")
class ControllerBoundaryTest {

  private static final String BASE = "com.muscat.user";
  private static final JavaClasses CLASSES = new ClassFileImporter()
    .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
    .importPackages(BASE);

  @Test
  @DisplayName("컨트롤러 응답(제네릭 안쪽 포함)에 엔티티가 없다")
  void responsesHaveNoEntities() {
    List<String> exposed = new ArrayList<>();
    CLASSES.stream()
      .filter(javaClass -> javaClass.isAnnotatedWith(RestController.class))
      .map(javaClass -> javaClass.reflect())
      .forEach(controller -> {
        for (Method method : controller.getDeclaredMethods()) {
          if (exposesEntity(method.getGenericReturnType())) {
            exposed.add(controller.getSimpleName() + "." + method.getName());
          }
        }
      });
    assertThat(CLASSES.stream().anyMatch(javaClass -> javaClass.isAnnotatedWith(RestController.class))).isTrue();
    assertThat(exposed).as("엔티티를 내는 컨트롤러 메서드").isEmpty();
  }

  @Test
  @DisplayName("컨트롤러는 리포지토리를 직접 부르지 않고 서비스를 거친다")
  void controllersDoNotUseRepositories() {
    noClasses().that().resideInAPackage(BASE + ".domain..controller..")
      .should().dependOnClassesThat().resideInAPackage(BASE + ".domain..repository..")
      .check(CLASSES);
  }

  private static boolean exposesEntity(Type type) {
    if (type instanceof Class<?> raw) {
      return raw.isAnnotationPresent(Entity.class);
    }
    if (type instanceof ParameterizedType parameterized) {
      for (Type argument : parameterized.getActualTypeArguments()) {
        if (exposesEntity(argument)) {
          return true;
        }
      }
      return exposesEntity(parameterized.getRawType());
    }
    return false;
  }
}
