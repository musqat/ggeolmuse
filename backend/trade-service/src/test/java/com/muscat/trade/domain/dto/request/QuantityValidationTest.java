package com.muscat.trade.domain.dto.request;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.validation.Validation;
import jakarta.validation.Validator;
import java.math.BigDecimal;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

@DisplayName("주문 수량 검증")
class QuantityValidationTest {

  private static Validator validator;

  @BeforeAll
  static void init() {
    validator = Validation.buildDefaultValidatorFactory().getValidator();
  }

  private static long quantityViolations(String quantity) {
    TradeRequestDto request = new TradeRequestDto();
    request.setQuantity(new BigDecimal(quantity));
    return validator.validate(request).stream()
      .filter(v -> v.getPropertyPath().toString().equals("quantity"))
      .count();
  }

  @ParameterizedTest
  @ValueSource(strings = {"1", "0.000001", "10.5", "999999999.999999"})
  @DisplayName("소수 여섯째 자리 · 정수 아홉 자리까지 받는다")
  void acceptsColumnScale(String quantity) {
    assertThat(quantityViolations(quantity)).isZero();
  }

  @ParameterizedTest
  @ValueSource(strings = {"0.9999996", "1000000000"})
  @DisplayName("저장 칸보다 소수가 길거나 정수가 큰 수량은 막는다")
  void rejectsBeyondColumnScale(String quantity) {
    assertThat(quantityViolations(quantity)).isPositive();
  }
}
