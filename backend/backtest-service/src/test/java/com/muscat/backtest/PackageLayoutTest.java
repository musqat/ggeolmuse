package com.muscat.backtest;

import static org.assertj.core.api.Assertions.assertThat;

import com.muscat.commonlib.exception.BaseException;
import com.muscat.commonlib.exception.ErrorCode;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.AnnotatedBeanDefinition;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.type.AnnotationMetadata;
import org.springframework.core.type.filter.AnnotationTypeFilter;
import org.springframework.core.type.filter.AssignableTypeFilter;
import org.springframework.core.type.filter.TypeFilter;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@DisplayName("패키지 이름 규칙")
class PackageLayoutTest {

  private static final String BASE = "com.muscat.backtest";

  @Test
  @DisplayName("컨트롤러는 api.controller 에 있다")
  void controllers() {
    assertThat(packagesOf(new AnnotationTypeFilter(RestController.class)))
      .containsExactly(BASE + ".api.controller");
  }

  @Test
  @DisplayName("예외와 예외 핸들러는 common.exception 에 있다")
  void exceptions() {
    assertThat(packagesOf(new AssignableTypeFilter(BaseException.class)))
      .containsExactly(BASE + ".common.exception");
    assertThat(packagesOf(new AnnotationTypeFilter(RestControllerAdvice.class)))
      .containsExactly(BASE + ".common.exception");
  }

  @Test
  @DisplayName("응답 코드는 common.enums.response 에 있다")
  void responseCodes() {
    assertThat(packagesOf(new AssignableTypeFilter(ErrorCode.class)))
      .containsExactly(BASE + ".common.enums.response");
  }

  @Test
  @DisplayName("domain 아래는 계층 폴더와 계산 폴더(analysis · strategy · engine · calculation) · 포트 · 검증 폴더만 둠")
  void domainByLayer() {
    assertThat(packagesOf((reader, factory) -> true))
      .filteredOn(name -> name.startsWith(BASE + ".domain"))
      .isNotEmpty()
      .allMatch(name -> name.matches("com\\.muscat\\.backtest\\.domain\\.(analysis|calculation|dto|engine|entity|mapper|model|port|repository|service|strategy|validation)(\\..+)?"));
  }

  @Test
  @DisplayName("domain.service 바로 아래는 인터페이스만 두고 구현은 impl(이름 끝 Impl) · 도우미는 support 에 둔다")
  void serviceLayout() {
    String service = BASE + ".domain.service";
    List<AnnotationMetadata> classes = scan((reader, factory) -> true).stream()
      .filter(metadata -> !metadata.hasEnclosingClass() && packageOf(metadata.getClassName()).startsWith(service))
      .toList();
    assertThat(classes)
      .filteredOn(metadata -> packageOf(metadata.getClassName()).equals(service))
      .isNotEmpty()
      .allMatch(AnnotationMetadata::isInterface, "인터페이스");
    assertThat(classes)
      .filteredOn(metadata -> !packageOf(metadata.getClassName()).equals(service))
      .allMatch(metadata -> packageOf(metadata.getClassName()).equals(service + ".support")
        || packageOf(metadata.getClassName()).equals(service + ".impl") && metadata.getClassName().endsWith("Impl"), "impl 의 Impl 또는 support");
  }

  // 본 코드 클래스만 보고 테스트 클래스는 뺌
  private static List<AnnotationMetadata> scan(TypeFilter filter) {
    ClassPathScanningCandidateComponentProvider scanner = new ClassPathScanningCandidateComponentProvider(false) {
      @Override
      protected boolean isCandidateComponent(AnnotatedBeanDefinition definition) {
        return true;
      }
    };
    scanner.addIncludeFilter(filter);
    return scanner.findCandidateComponents(BASE).stream()
      .filter(definition -> !definition.getResourceDescription().contains("test-classes"))
      .map(definition -> ((AnnotatedBeanDefinition) definition).getMetadata())
      .toList();
  }

  private static List<String> packagesOf(TypeFilter filter) {
    return scan(filter).stream().map(metadata -> packageOf(metadata.getClassName())).distinct().toList();
  }

  private static String packageOf(String className) {
    return className.substring(0, className.lastIndexOf('.'));
  }
}
