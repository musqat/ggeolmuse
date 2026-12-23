package com.muscat.user.domain.account.entity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.muscat.user.common.enums.response.AccountResponse;
import com.muscat.user.common.exception.AccountException;
import java.math.BigDecimal;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

@DisplayName("환전 방향")
class ExchangeDirectionTest {

  @Test
  @DisplayName("통화 코드 둘로 방향을 찾는다")
  void of_Supported() {
    assertThat(ExchangeDirection.of("KRW", "USD")).isEqualTo(ExchangeDirection.KRW_TO_USD);
    assertThat(ExchangeDirection.of("USD", "KRW")).isEqualTo(ExchangeDirection.USD_TO_KRW);
  }

  @ParameterizedTest(name = "{0} → {1}")
  @CsvSource({"KRW, KRW", "USD, USD", "EUR, USD", "krw, USD", ", USD", "KRW,"})
  @DisplayName("지원하지 않는 조합은 통화 오류로 거절한다")
  void of_Unsupported(String from, String to) {
    assertThatThrownBy(() -> ExchangeDirection.of(from, to))
      .isInstanceOf(AccountException.class)
      .extracting("code").isEqualTo(AccountResponse.INVALID_CURRENCY);
  }

  @Test
  @DisplayName("받는 금액은 달러면 센트, 원화면 원 단위로 반올림한다")
  void convert_RoundsToReceivedCurrency() {
    assertThat(ExchangeDirection.KRW_TO_USD.convert(new BigDecimal("1000000"), new BigDecimal("1300"))).isEqualTo("769.23");
    assertThat(ExchangeDirection.USD_TO_KRW.convert(new BigDecimal("333.33"), new BigDecimal("1350.5"))).isEqualTo("450162");
  }

  @Test
  @DisplayName("중복 요청 키 지문에 쓰는 이름은 바뀌지 않는다")
  void names_Stable() {
    assertThat(ExchangeDirection.values()).extracting(Enum::name).containsExactly("KRW_TO_USD", "USD_TO_KRW");
  }
}
