package com.muscat.backtest.domain.dto.request;

import static org.assertj.core.api.Assertions.assertThat;

import com.muscat.backtest.domain.model.StrategyParameter;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import java.math.BigDecimal;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

@DisplayName("요청 금액 상한")
class AmountLimitTest {

  private static Stream<Arguments> amounts() {
    return Stream.of(
      Arguments.of(SimulationRequest.class, "investmentAmount"),
      Arguments.of(SymbolComparisonRequest.class, "investmentAmount"),
      Arguments.of(StrategyComparisonRequest.class, "investmentAmount"),
      Arguments.of(StrategyParameter.class, "amountPerPurchase"),
      Arguments.of(DcaStrategyRequest.class, "amountPerPurchase"),
      Arguments.of(DcaStrategyRequest.class, "totalInvestmentLimit"),
      Arguments.of(ConditionalStrategyRequest.class, "amountPerPurchase"),
      Arguments.of(ConditionalStrategyRequest.class, "totalInvestment"),
      Arguments.of(MaCrossStrategyRequest.class, "investmentAmount"),
      Arguments.of(MaBandStrategyRequest.class, "investmentAmount"));
  }

  @ParameterizedTest(name = "{0} {1}")
  @MethodSource("amounts")
  @DisplayName("금액은 1조원 미만까지 받는다")
  void amount_LimitedBelowOneTrillion(Class<?> request, String field) {
    try (ValidatorFactory factory = Validation.buildDefaultValidatorFactory()) {
      Validator validator = factory.getValidator();
      assertThat(validator.validateValue(request, field, new BigDecimal("999999999999.99"))).isEmpty();
      assertThat(validator.validateValue(request, field, new BigDecimal("1000000000000")))
        .extracting(ConstraintViolation::getMessage).singleElement().asString().contains("1조원 미만");
    }
  }
}
