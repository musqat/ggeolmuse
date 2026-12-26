package com.muscat.trade.domain.dto.request;

import static org.assertj.core.api.Assertions.assertThat;

import com.muscat.trade.common.enums.type.PriceType;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import java.math.BigDecimal;
import java.util.Set;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("직접입력 가격 검증")
class ManualPriceValidationTest {

  private static Validator validator;

  @BeforeAll
  static void init() {
    validator = Validation.buildDefaultValidatorFactory().getValidator();
  }

  // 직접입력 가격 규칙의 위반만 셈(다른 필드 제약과 섞이지 않게)
  private static long manualPriceViolations(Set<? extends ConstraintViolation<?>> violations) {
    return violations.stream()
      .filter(v -> v.getPropertyPath().toString().equals("manualPriceValid"))
      .count();
  }

  // 직접입력 가격의 자릿수 위반만 셈
  private static long digitsViolations(Set<? extends ConstraintViolation<?>> violations) {
    return violations.stream()
      .filter(v -> v.getPropertyPath().toString().equals("manualPrice"))
      .filter(v -> v.getConstraintDescriptor().getAnnotation() instanceof Digits)
      .count();
  }

  private static TradeRequestDto trade(PriceType type, String manualPrice) {
    TradeRequestDto request = new TradeRequestDto();
    request.setPriceType(type);
    request.setManualPrice(manualPrice == null ? null : new BigDecimal(manualPrice));
    return request;
  }

  private static TradingCapacityRequestDto capacity(PriceType type, String manualPrice) {
    TradingCapacityRequestDto request = new TradingCapacityRequestDto();
    request.setPriceType(type);
    request.setManualPrice(manualPrice == null ? null : new BigDecimal(manualPrice));
    return request;
  }

  @Test
  @DisplayName("거래: 직접입력인데 가격이 없으면 막고, 가격이 있거나 직접입력이 아니면 통과한다")
  void tradeRequest() {
    assertThat(manualPriceViolations(validator.validate(trade(PriceType.MANUAL, null)))).isEqualTo(1);
    assertThat(manualPriceViolations(validator.validate(trade(PriceType.MANUAL, "150.00")))).isZero();
    assertThat(manualPriceViolations(validator.validate(trade(PriceType.CLOSE, null)))).isZero();
  }

  @Test
  @DisplayName("거래 가능량: 직접입력인데 가격이 없으면 막고, 가격이 있거나 직접입력이 아니면 통과한다")
  void capacityRequest() {
    assertThat(manualPriceViolations(validator.validate(capacity(PriceType.MANUAL, null)))).isEqualTo(1);
    assertThat(manualPriceViolations(validator.validate(capacity(PriceType.MANUAL, "150.00")))).isZero();
    assertThat(manualPriceViolations(validator.validate(capacity(PriceType.CLOSE, null)))).isZero();
    assertThat(manualPriceViolations(validator.validate(capacity(null, null)))).isZero();
  }

  @Test
  @DisplayName("거래: 직접입력 가격은 정수 13자리 · 소수 6자리까지 통과하고 넘으면 막는다")
  void tradeRequestDigits() {
    assertThat(digitsViolations(validator.validate(trade(PriceType.MANUAL, "150.123456")))).isZero();
    assertThat(digitsViolations(validator.validate(trade(PriceType.MANUAL, "1234567890123.123456")))).isZero();
    assertThat(digitsViolations(validator.validate(trade(PriceType.MANUAL, "150.1234567")))).isEqualTo(1);
    assertThat(digitsViolations(validator.validate(trade(PriceType.MANUAL, "12345678901234")))).isEqualTo(1);
  }

  @Test
  @DisplayName("거래 가능량: 직접입력 가격은 정수 13자리 · 소수 6자리까지 통과하고 넘으면 막는다")
  void capacityRequestDigits() {
    assertThat(digitsViolations(validator.validate(capacity(PriceType.MANUAL, "150.123456")))).isZero();
    assertThat(digitsViolations(validator.validate(capacity(PriceType.MANUAL, "1234567890123.123456")))).isZero();
    assertThat(digitsViolations(validator.validate(capacity(PriceType.MANUAL, "150.1234567")))).isEqualTo(1);
    assertThat(digitsViolations(validator.validate(capacity(PriceType.MANUAL, "12345678901234")))).isEqualTo(1);
  }

  @Test
  @DisplayName("직접입력 가격은 체결가 칸의 가장 작은 값(0.000001)부터 통과하고 0 이하는 막는다")
  void smallestManualPrice() {
    for (String price : new String[]{"0.0349", "0.000001"}) {
      assertThat(minViolations(validator.validate(trade(PriceType.MANUAL, price)))).isZero();
      assertThat(minViolations(validator.validate(capacity(PriceType.MANUAL, price)))).isZero();
    }
    for (String price : new String[]{"0", "-0.01"}) {
      assertThat(minViolations(validator.validate(trade(PriceType.MANUAL, price)))).isEqualTo(1);
      assertThat(minViolations(validator.validate(capacity(PriceType.MANUAL, price)))).isEqualTo(1);
    }
  }

  // 직접입력 가격의 최솟값 위반만 셈
  private static long minViolations(Set<? extends ConstraintViolation<?>> violations) {
    return violations.stream()
      .filter(v -> v.getPropertyPath().toString().equals("manualPrice"))
      .filter(v -> v.getConstraintDescriptor().getAnnotation() instanceof DecimalMin)
      .count();
  }
}
