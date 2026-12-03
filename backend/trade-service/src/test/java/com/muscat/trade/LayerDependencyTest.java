package com.muscat.trade;

import static com.tngtech.archunit.base.DescribedPredicate.not;
import static com.tngtech.archunit.core.domain.JavaClass.Predicates.belongToAnyOf;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static org.assertj.core.api.Assertions.assertThat;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("계층 참조 규칙")
class LayerDependencyTest {

  private static final String BASE = "com.muscat.trade";
  private static final JavaClasses CLASSES = new ClassFileImporter()
    .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
    .importPackages(BASE);

  // infra 를 아직 직접 부르는 domain 클래스(고치면 빼고, 더하지 않음)
  private static final List<Class<?>> DOMAIN_USES_INFRA = List.of(
    com.muscat.trade.domain.service.DividendBackfillService.class,
    com.muscat.trade.domain.service.DividendPayoutService.class,
    com.muscat.trade.domain.service.PortfolioStatsCalculator.class,
    com.muscat.trade.domain.service.PortfolioStatsReader.class,
    com.muscat.trade.domain.service.PortfolioStatsService.class,
    com.muscat.trade.domain.service.StockSplitBackfillService.class,
    com.muscat.trade.domain.service.StockSplitService.class,
    com.muscat.trade.domain.service.impl.HoldingsServiceImpl.class,
    com.muscat.trade.domain.service.impl.MarketDataServiceImpl.class,
    com.muscat.trade.domain.service.impl.TradingServiceImpl.class);

  // domain · infra 를 아직 부르는 common 클래스(고치면 빼고, 더하지 않음)
  private static final List<Class<?>> COMMON_USES_INNER = List.of(
    com.muscat.trade.common.metrics.TradeMetrics.class,
    com.muscat.trade.common.util.TradeUtils.class);

  @Test
  @DisplayName("domain 은 infra 를 참조하지 않음(허용 목록 빼고)")
  void domainDoesNotUseInfra() {
    noClasses().that().resideInAPackage(BASE + ".domain..")
      .and(not(belongToAnyOf(DOMAIN_USES_INFRA.toArray(Class<?>[]::new))))
      .should().dependOnClassesThat().resideInAPackage(BASE + ".infra..")
      .allowEmptyShould(true)
      .check(CLASSES);
  }

  @Test
  @DisplayName("common 은 domain · infra 를 참조하지 않음(허용 목록 빼고)")
  void commonDoesNotUseDomainOrInfra() {
    noClasses().that().resideInAPackage(BASE + ".common..")
      .and(not(belongToAnyOf(COMMON_USES_INNER.toArray(Class<?>[]::new))))
      .should().dependOnClassesThat().resideInAnyPackage(BASE + ".domain..", BASE + ".infra..")
      .allowEmptyShould(true)
      .check(CLASSES);
  }

  @Test
  @DisplayName("허용 목록의 클래스는 아직 그 참조가 있음(고친 클래스가 목록에 남지 않게)")
  void allowListHoldsOnlyViolations() {
    assertThat(CLASSES).isNotEmpty();
    DOMAIN_USES_INFRA.forEach(type -> assertThat(uses(type, ".infra.")).as(type.getName()).isTrue());
    COMMON_USES_INNER.forEach(type -> assertThat(uses(type, ".domain.", ".infra.")).as(type.getName()).isTrue());
  }

  // 클래스(안쪽 클래스 포함)가 BASE 아래 그 계층의 타입을 참조하는지
  private static boolean uses(Class<?> type, String... layers) {
    return CLASSES.stream()
      .filter(belongToAnyOf(type))
      .flatMap(javaClass -> javaClass.getDirectDependenciesFromSelf().stream())
      .map(dependency -> dependency.getTargetClass().getPackageName() + ".")
      .anyMatch(target -> Arrays.stream(layers).anyMatch(layer -> target.startsWith(BASE + layer)));
  }
}
