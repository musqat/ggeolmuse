package com.muscat.commonlib.util;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.muscat.commonlib.exception.BusinessException;
import com.muscat.commonlib.exception.CommonResponse;
import java.math.BigDecimal;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

@DisplayName("금액 · 환율 계산")
class AmountsTest {

  private static final BigDecimal RATE = new BigDecimal("1300");

  // 공통 오류 코드로 막힘
  private static void rejects(ThrowingCallable call, CommonResponse code) {
    assertThatThrownBy(call).isInstanceOf(BusinessException.class).extracting("code").isEqualTo(code);
  }

  @Test
  @DisplayName("500 ~ 2000원은 경계를 포함해 정상 범위이고, 밖이거나 없으면 아니다")
  void exchangeRateRange() {
    assertThat(Amounts.isExchangeRateInRange(new BigDecimal("500"))).isTrue();
    assertThat(Amounts.isExchangeRateInRange(new BigDecimal("2000"))).isTrue();
    assertThat(Amounts.isExchangeRateInRange(new BigDecimal("499.999999"))).isFalse();
    assertThat(Amounts.isExchangeRateInRange(new BigDecimal("2000.000001"))).isFalse();
    assertThat(Amounts.isExchangeRateInRange(null)).isFalse();
  }

  @Test
  @DisplayName("환율 검증은 0 이하와 정상 범위 밖을 예외로 막는다")
  void validateExchangeRate() {
    assertThatCode(() -> Amounts.validateExchangeRate(new BigDecimal("1331.5"))).doesNotThrowAnyException();
    rejects(() -> Amounts.validateExchangeRate(BigDecimal.ZERO), CommonResponse.INVALID_EXCHANGE_RATE);
    rejects(() -> Amounts.validateExchangeRate(new BigDecimal("13.315")), CommonResponse.EXCHANGE_RATE_OUT_OF_RANGE);
  }

  @Nested
  @DisplayName("반올림")
  class Rounding {

    @Test
    @DisplayName("원화는 정수, 달러는 센트, 환율은 소수 여섯째 자리로 반올림하고 값이 없으면 0 이다")
    void roundsByCurrency() {
      assertThat(Amounts.roundKrw(new BigDecimal("1234.5"))).isEqualByComparingTo("1235");
      assertThat(Amounts.roundUsd(new BigDecimal("1.005"))).isEqualByComparingTo("1.01");
      assertThat(Amounts.roundExchangeRate(new BigDecimal("1331.1234565"))).isEqualByComparingTo("1331.123457");
      assertThat(Amounts.roundKrw(null)).isEqualByComparingTo("0");
      assertThat(Amounts.roundUsd(null)).isEqualByComparingTo("0");
      assertThat(Amounts.roundExchangeRate(null)).isEqualByComparingTo("0");
    }
  }

  @Nested
  @DisplayName("환전")
  class Exchange {

    @Test
    @DisplayName("원화를 달러로 바꾸면 센트에서, 달러를 원화로 바꾸면 원에서 반올림한다")
    void convertsAndRounds() {
      assertThat(Amounts.convertKrwToUsd(new BigDecimal("10000"), RATE)).isEqualByComparingTo("7.69");
      assertThat(Amounts.convertUsdToKrw(new BigDecimal("7.69"), new BigDecimal("1300.5"))).isEqualByComparingTo("10001");
      assertThat(Amounts.calculateKrwToUsd(new BigDecimal("10000"), RATE)).isEqualByComparingTo("7.69");
      assertThat(Amounts.calculateUsdToKrw(BigDecimal.TEN, RATE)).isEqualByComparingTo("13000");
    }

    @Test
    @DisplayName("금액이나 환율이 없거나 0 이하이면 막는다")
    void rejectsMissingOrNonPositiveInputs() {
      rejects(() -> Amounts.convertKrwToUsd(BigDecimal.ZERO, RATE), CommonResponse.INVALID_AMOUNT);
      rejects(() -> Amounts.convertUsdToKrw(BigDecimal.ONE, null), CommonResponse.INVALID_EXCHANGE_RATE);
      rejects(() -> Amounts.calculateKrwToUsd(null, RATE), CommonResponse.INVALID_AMOUNT);
      rejects(() -> Amounts.calculateUsdToKrw(BigDecimal.TEN, BigDecimal.ZERO), CommonResponse.INVALID_EXCHANGE_RATE);
    }

    @Test
    @DisplayName("통화별 최소 금액과 원화 1회 최대 금액을 넘는 환전은 막는다")
    void enforcesExchangeLimits() {
      rejects(() -> Amounts.calculateKrwToUsd(new BigDecimal("999"), RATE), CommonResponse.INSUFFICIENT_AMOUNT);
      rejects(() -> Amounts.calculateUsdToKrw(new BigDecimal("0.99"), RATE), CommonResponse.INSUFFICIENT_AMOUNT);
      rejects(() -> Amounts.calculateKrwToUsd(new BigDecimal("50000001"), RATE), CommonResponse.EXCESSIVE_AMOUNT);
      assertThatCode(() -> Amounts.calculateKrwToUsd(new BigDecimal("50000000"), RATE)).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("정상 범위 밖 환율이어도 환전 계산은 한다")
    void convertsWithOutOfRangeRate() {
      assertThat(Amounts.calculateUsdToKrw(BigDecimal.TEN, new BigDecimal("3000"))).isEqualByComparingTo("30000");
    }

    @Test
    @DisplayName("지원하지 않는 통화의 최소 금액 검사는 막는다")
    void rejectsUnsupportedCurrency() {
      rejects(() -> Amounts.validateMinimumExchangeAmount(BigDecimal.TEN, "EUR"), CommonResponse.INVALID_CURRENCY);
    }
  }

  @Nested
  @DisplayName("잔액 검증")
  class Balance {

    @Test
    @DisplayName("잔액이 없거나 필요 금액보다 적으면 막고 같거나 많으면 통과한다")
    void requiresSufficientBalance() {
      rejects(() -> Amounts.validateSufficientBalance(null, BigDecimal.ONE, "USD"), CommonResponse.INSUFFICIENT_BALANCE);
      rejects(() -> Amounts.validateSufficientBalance(new BigDecimal("0.99"), BigDecimal.ONE, "USD"), CommonResponse.INSUFFICIENT_BALANCE);
      assertThatCode(() -> Amounts.validateSufficientBalance(BigDecimal.ONE, BigDecimal.ONE, "USD"))
        .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("필요 금액이 0 이하이면 막는다")
    void rejectsNonPositiveRequiredAmount() {
      rejects(() -> Amounts.validateSufficientBalance(BigDecimal.TEN, BigDecimal.ZERO, "USD"), CommonResponse.INVALID_AMOUNT);
    }
  }

  @Nested
  @DisplayName("비교 · 표시 · 계산")
  class CompareFormatCalculate {

    @Test
    @DisplayName("같은지는 통화 정밀도로 반올림해 보고, 둘 다 없으면 같고 하나만 없으면 다르다")
    void comparesByCurrencyScale() {
      assertThat(Amounts.isEqual(new BigDecimal("1000.4"), new BigDecimal("1000"), "KRW")).isTrue();
      assertThat(Amounts.isEqual(new BigDecimal("1.004"), new BigDecimal("1.00"), "USD")).isTrue();
      assertThat(Amounts.isEqual(new BigDecimal("1.006"), new BigDecimal("1.00"), "USD")).isFalse();
      assertThat(Amounts.isEqual(null, null, "KRW")).isTrue();
      assertThat(Amounts.isEqual(BigDecimal.ONE, null, "KRW")).isFalse();
    }

    @Test
    @DisplayName("원화는 천 단위 쉼표와 원, 달러는 $ 와 센트, 그 밖 통화는 숫자 뒤에 통화를 붙이고 값이 없으면 0 이다")
    void formatsByCurrency() {
      assertThat(Amounts.formatAmount(new BigDecimal("1234567.5"), "KRW")).isEqualTo("1,234,568원");
      assertThat(Amounts.formatAmount(new BigDecimal("1234.5"), "usd")).isEqualTo("$1,234.50");
      assertThat(Amounts.formatAmount(new BigDecimal("3.5"), "EUR")).isEqualTo("3.5 EUR");
      assertThat(Amounts.formatAmount(null, "KRW")).isEqualTo("0");
    }

    @Test
    @DisplayName("더하기 · 빼기는 없는 값을 0 으로 보고, 곱하기는 하나라도 없으면 0 이다")
    void treatsMissingValues() {
      assertThat(Amounts.add(null, BigDecimal.ONE)).isEqualByComparingTo("1");
      assertThat(Amounts.add(BigDecimal.ONE, null)).isEqualByComparingTo("1");
      assertThat(Amounts.subtract(null, BigDecimal.ONE)).isEqualByComparingTo("-1");
      assertThat(Amounts.subtract(BigDecimal.ONE, null)).isEqualByComparingTo("1");
      assertThat(Amounts.multiply(new BigDecimal("2"), new BigDecimal("3.5"))).isEqualByComparingTo("7");
      assertThat(Amounts.multiply(null, BigDecimal.ONE)).isEqualByComparingTo("0");
    }

    @Test
    @DisplayName("수익률은 기준값 대비 백분율을 소수 둘째 자리로 내고, 기준값이 없거나 0 이면 막는다")
    void returnRate() {
      assertThat(Amounts.calculateReturnRate(new BigDecimal("100"), new BigDecimal("112.345"))).isEqualByComparingTo("12.35");
      assertThat(Amounts.calculateReturnRate(new BigDecimal("100"), null)).isEqualByComparingTo("-100");
      rejects(() -> Amounts.calculateReturnRate(BigDecimal.ZERO, BigDecimal.ONE), CommonResponse.INVALID_BASE_VALUE);
      rejects(() -> Amounts.calculateReturnRate(null, BigDecimal.ONE), CommonResponse.INVALID_BASE_VALUE);
    }
  }

  @Test
  @DisplayName("비율은 소수 둘째 자리에서 반올림하고 기준이 0 이면 0 이다")
  void percent() {
    assertThat(Amounts.percent(new BigDecimal("1"), new BigDecimal("3"))).isEqualByComparingTo("33.33");
    assertThat(Amounts.percent(new BigDecimal("-5"), new BigDecimal("8"))).isEqualByComparingTo("-62.50");
    assertThat(Amounts.percent(BigDecimal.TEN, BigDecimal.ZERO)).isEqualTo(new BigDecimal("0.00"));
  }

  @Test
  @DisplayName("달러를 원으로 바꿀 때 환율이 없으면 0 원이다")
  void usdToKrwWithoutRate() {
    assertThat(Amounts.usdToKrwOrZero(new BigDecimal("1.50"), new BigDecimal("1350"))).isEqualByComparingTo("2025");
    assertThat(Amounts.usdToKrwOrZero(new BigDecimal("1.50"), null)).isEqualByComparingTo("0");
  }
}
