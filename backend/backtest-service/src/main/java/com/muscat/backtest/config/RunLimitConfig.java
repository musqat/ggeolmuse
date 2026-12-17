package com.muscat.backtest.config;

import com.muscat.backtest.common.web.BacktestRunLimiter;
import java.time.Duration;
import java.util.concurrent.Semaphore;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

// 분석 · 시뮬레이션 경로의 동시 실행 상한(기본 10자리, 민감도 격자는 요청 하나가 기본 5자리, 자리가 없으면 기본 5초까지 기다림)
@Configuration
public class RunLimitConfig implements WebMvcConfigurer {

  private static final String SENSITIVITY = "/api/analysis/strategy/ma-cross/sensitivity";

  private final int maxConcurrentRuns;
  private final int sensitivityPermits;
  private final Duration wait;

  public RunLimitConfig(@Value("${backtest.run-limit.max-concurrent:10}") int maxConcurrentRuns,
                        @Value("${backtest.run-limit.sensitivity-permits:5}") int sensitivityPermits,
                        @Value("${backtest.run-limit.wait:5s}") Duration wait) {
    this.maxConcurrentRuns = maxConcurrentRuns;
    this.sensitivityPermits = sensitivityPermits;
    this.wait = wait;
  }

  // 두 경로가 자리 하나를 나눠 씀(격자 자리는 전체 자리를 넘지 않게)
  @Override
  public void addInterceptors(InterceptorRegistry registry) {
    Semaphore slots = new Semaphore(maxConcurrentRuns);
    registry.addInterceptor(new BacktestRunLimiter(slots, 1, wait))
      .addPathPatterns("/api/analysis/**", "/api/trading-simulation/**")
      .excludePathPatterns(SENSITIVITY);
    registry.addInterceptor(new BacktestRunLimiter(slots, Math.min(sensitivityPermits, maxConcurrentRuns), wait))
      .addPathPatterns(SENSITIVITY);
  }
}
