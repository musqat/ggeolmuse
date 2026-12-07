package com.muscat.commonlib.config;

import com.muscat.commonlib.security.ServiceTokenProvider;
import feign.Logger;
import feign.RequestInterceptor;
import feign.Retryer;
import feign.codec.DefaultErrorDecoder;
import feign.codec.ErrorDecoder;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;

// 서비스 Feign 클라이언트 공통 설정(로그 · 재시도 · 토큰 전달)
@Configuration
@Slf4j
public class FeignConfig {

  private static final String INTERNAL_PATH = "/api/internal/";

  @Bean
  public Logger.Level feignLoggerLevel() {
    return Logger.Level.BASIC;
  }

  // Feign 자체 재시도 끔(재시도는 Resilience4j 만)
  @Bean
  public Retryer retryer() {
    return Retryer.NEVER_RETRY;
  }

  @Bean
  public ServiceTokenProvider serviceTokenProvider(Environment environment) {
    return ServiceTokenProvider.fromEnvironment(environment);
  }

  // 내부 경로가 401 · 403 으로 거부한 호출 수(서비스 클라이언트 역할 · 호출 쌍 어긋남 알림용, 기동 때 0 으로 둠)
  @Bean
  public ErrorDecoder errorDecoder(MeterRegistry registry) {
    Counter unauthorized = rejected(registry, 401);
    Counter forbidden = rejected(registry, 403);
    ErrorDecoder delegate = new DefaultErrorDecoder();
    return (methodKey, response) -> {
      int status = response.status();
      if ((status == 401 || status == 403) && response.request().url().contains(INTERNAL_PATH)) {
        (status == 401 ? unauthorized : forbidden).increment();
      }
      return delegate.decode(methodKey, response);
    };
  }

  private static Counter rejected(MeterRegistry registry, int status) {
    return Counter.builder("internal.call.rejected").tag("status", String.valueOf(status)).register(registry);
  }

  // 내부 경로는 서비스 토큰(못 받으면 보내지 않고 그 오류), 나머지 경로는 요청한 사용자의 토큰
  @Bean
  public RequestInterceptor jwtTokenInterceptor(ServiceTokenProvider serviceTokenProvider) {
    return requestTemplate -> {
      if (requestTemplate.path().startsWith(INTERNAL_PATH)) {
        requestTemplate.header("Authorization", "Bearer " + serviceTokenProvider.token());
        return;
      }
      try {
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null && authentication.getPrincipal() instanceof Jwt jwt) {
          String token = jwt.getTokenValue();
          requestTemplate.header("Authorization", "Bearer " + token);
        }
      } catch (Exception e) {
        log.warn("JWT 토큰 처리 오류: path={}, error={}", requestTemplate.path(), e.getMessage());
      }
    };
  }
}
