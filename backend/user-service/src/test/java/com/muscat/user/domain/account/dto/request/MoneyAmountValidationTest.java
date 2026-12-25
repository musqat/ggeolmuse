package com.muscat.user.domain.account.dto.request;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.validation.Validation;
import jakarta.validation.Validator;
import java.math.BigDecimal;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

@DisplayName("입금 · 환전 금액 자릿수")
class MoneyAmountValidationTest {

  private static Validator validator;

  @BeforeAll
  static void init() {
    validator = Validation.buildDefaultValidatorFactory().getValidator();
  }

  private static boolean exchangeValid(String from, String amount) {
    ExchangeRequestDto request = new ExchangeRequestDto(from, "KRW".equals(from) ? "USD" : "KRW",
      new BigDecimal(amount), new BigDecimal("1350.00"));
    return validator.validate(request).isEmpty();
  }

  @ParameterizedTest
  @CsvSource({"KRW,100000, true", "KRW,100000.00, true", "KRW,100000.5, false", "USD,100.25, true",
    "USD,100.004, false"})
  @DisplayName("원화는 원 단위, 달러는 센트까지만 환전한다")
  void exchangeAmountScaleFollowsCurrency(String from, String amount, boolean valid) {
    assertThat(exchangeValid(from, amount)).isEqualTo(valid);
  }

  @ParameterizedTest
  @CsvSource({"999999999999, 1350, true", "1000000000000, 1350, false", "1e300000000, 1350, false",
    "100000, 1350.123456, true", "100000, 1e300000000, false", "100000, 1350.12345678901, false"})
  @DisplayName("환전 금액은 1조 미만, 환율은 정수 6자리 · 소수 10자리까지만 받는다")
  void exchangeRejectsHugeNumbers(String amount, String rate, boolean valid) {
    ExchangeRequestDto request = new ExchangeRequestDto("KRW", "USD", new BigDecimal(amount), new BigDecimal(rate));

    assertThat(validator.validate(request).isEmpty()).isEqualTo(valid);
  }

  @ParameterizedTest
  @ValueSource(strings = {"1000.5", "1000000000000"})
  @DisplayName("원 아래 자리나 1조 원 이상 입금은 막는다")
  void depositRejectsFractionAndHuge(String amount) {
    assertThat(validator.validate(new KrwDepositRequestDto(new BigDecimal(amount)))).isNotEmpty();
  }

  @ParameterizedTest
  @ValueSource(strings = {"1000", "999999999999"})
  @DisplayName("원 단위 1조 원 미만 입금은 받는다")
  void depositAcceptsWholeWon(String amount) {
    assertThat(validator.validate(new KrwDepositRequestDto(new BigDecimal(amount)))).isEmpty();
  }
}
