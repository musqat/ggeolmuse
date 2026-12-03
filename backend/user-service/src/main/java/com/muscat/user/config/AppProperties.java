package com.muscat.user.config;

import java.math.BigDecimal;
import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

@Data
@ConfigurationProperties(prefix = "app")
public class AppProperties {

  private Oauth oauth = new Oauth();
  private Auth auth = new Auth();
  private AccountSettings account = new AccountSettings();
  private ExchangeRateSettings exchangeRate = new ExchangeRateSettings();

  @Data
  public static class Oauth {

    // 브라우저가 구글 로그인(PKCE)으로 토큰을 받는 public client(받은 refresh token 의 갱신 · 로그아웃도 이 client, 프론트 VITE_KEYCLOAK_CLIENT_ID 와 같음)
    private String publicClientId = "ggeolmuse-frontend";
  }

  // refresh token 쿠키(RefreshTokenCookie)
  @Data
  public static class Auth {

    // 브라우저 쪽 경로와 같음(게이트웨이가 경로를 그대로 넘김)
    private String refreshCookiePath = "/api/auth";

    // https 에서만 전송(브라우저는 http://localhost 도 안전한 출처로 봐 로컬 개발에서도 실림)
    private boolean refreshCookieSecure = true;
  }

  // 새 계좌(app.account)
  @Data
  public static class AccountSettings {

    // 처음 넣어 주는 가상 원화
    private BigDecimal initialKrwAmount = new BigDecimal("1000000");
  }

  // 환율 확인 범위 · 시세를 못 받을 때 쓰는 값(app.exchange-rate)
  @Data
  public static class ExchangeRateSettings {

    // 시세 환율로 받아들이는 범위
    private BigDecimal minValidRate = new BigDecimal("1000");
    private BigDecimal maxValidRate = new BigDecimal("2000");

    // 시세를 못 받을 때 쓰는 환율
    private BigDecimal fallbackRate = new BigDecimal("1350");

    // 환전 허용 환율은 저장된 환율의 (최저 − 이 비율) ~ (최고 + 이 비율)(직접 넣은 1원 같은 환율 차단, 범위가 데이터를 따라가 새 기록 환율도 통과)
    private BigDecimal exchangeTolerance = new BigDecimal("0.05");

    // market-data 에서 범위를 못 받을 때(장애 · 환율 데이터 없음) 대신 쓰는 범위
    private BigDecimal exchangeFallbackMin = new BigDecimal("1000");
    private BigDecimal exchangeFallbackMax = new BigDecimal("1650");
  }
}
