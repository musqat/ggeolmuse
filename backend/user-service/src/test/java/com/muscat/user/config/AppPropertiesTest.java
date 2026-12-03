package com.muscat.user.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;

@DisplayName("app 설정 묶음")
class AppPropertiesTest {

  private static AppProperties bind(Map<String, String> values) {
    return new Binder(new MapConfigurationPropertySource(values)).bind("app", AppProperties.class)
      .orElseGet(AppProperties::new);
  }

  @Test
  @DisplayName("설정 리포의 app.account · app.exchange-rate 키를 그대로 읽는다")
  void bindsAccountAndExchangeRateKeys() {
    AppProperties props = bind(Map.of(
      "app.account.initial-krw-amount", "500000",
      "app.exchange-rate.min-valid-rate", "900",
      "app.exchange-rate.max-valid-rate", "1900",
      "app.exchange-rate.fallback-rate", "1300",
      "app.exchange-rate.exchange-tolerance", "0.1",
      "app.exchange-rate.exchange-fallback-min", "950",
      "app.exchange-rate.exchange-fallback-max", "1600"));

    assertThat(props.getAccount().getInitialKrwAmount()).isEqualByComparingTo("500000");
    assertThat(props.getExchangeRate().getMinValidRate()).isEqualByComparingTo("900");
    assertThat(props.getExchangeRate().getMaxValidRate()).isEqualByComparingTo("1900");
    assertThat(props.getExchangeRate().getFallbackRate()).isEqualByComparingTo("1300");
    assertThat(props.getExchangeRate().getExchangeTolerance()).isEqualByComparingTo("0.1");
    assertThat(props.getExchangeRate().getExchangeFallbackMin()).isEqualByComparingTo("950");
    assertThat(props.getExchangeRate().getExchangeFallbackMax()).isEqualByComparingTo("1600");
  }

  @Test
  @DisplayName("값이 없으면 기본값(첫 원화 100만, 환율 1000 ~ 2000 · 대신 1350 · 허용 5% · 대신 범위 1000 ~ 1650)")
  void defaults() {
    AppProperties props = bind(Map.of());

    assertThat(props.getAccount().getInitialKrwAmount()).isEqualByComparingTo(new BigDecimal("1000000"));
    assertThat(props.getExchangeRate().getMinValidRate()).isEqualByComparingTo("1000");
    assertThat(props.getExchangeRate().getMaxValidRate()).isEqualByComparingTo("2000");
    assertThat(props.getExchangeRate().getFallbackRate()).isEqualByComparingTo("1350");
    assertThat(props.getExchangeRate().getExchangeTolerance()).isEqualByComparingTo("0.05");
    assertThat(props.getExchangeRate().getExchangeFallbackMin()).isEqualByComparingTo("1000");
    assertThat(props.getExchangeRate().getExchangeFallbackMax()).isEqualByComparingTo("1650");
  }
}
