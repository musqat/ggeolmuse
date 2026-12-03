package com.muscat.user.common.enums.type;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("통화 코드")
class CurrencyTypeTest {

  @Test
  @DisplayName("코드가 이름과 정확히 같을 때만 그 통화다(대소문자 · null 은 아님)")
  void is_ExactName() {
    assertThat(CurrencyType.KRW.is("KRW")).isTrue();
    assertThat(CurrencyType.KRW.is("USD")).isFalse();
    assertThat(CurrencyType.KRW.is("krw")).isFalse();
    assertThat(CurrencyType.USD.is(null)).isFalse();
  }

  @Test
  @DisplayName("코드로 통화를 찾고 모르는 코드 · null 이면 빈 값")
  void of_KnownCodesOnly() {
    assertThat(CurrencyType.of("USD")).contains(CurrencyType.USD);
    assertThat(CurrencyType.of("JPY")).isEmpty();
    assertThat(CurrencyType.of("usd")).isEmpty();
    assertThat(CurrencyType.of(null)).isEmpty();
  }
}
