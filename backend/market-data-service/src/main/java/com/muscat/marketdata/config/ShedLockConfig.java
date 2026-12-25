package com.muscat.marketdata.config;

import java.time.Duration;
import lombok.extern.slf4j.Slf4j;
import net.javacrumbs.shedlock.core.LockProvider;
import net.javacrumbs.shedlock.provider.redis.spring.RedisLockProvider;
import net.javacrumbs.shedlock.spring.annotation.EnableSchedulerLock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.connection.RedisConnectionFactory;

// ShedLock 설정: 스케줄 작업이 파드 하나에서만 돌게 함
@Slf4j
@Configuration
@EnableSchedulerLock(defaultLockAtMostFor = "10m")
public class ShedLockConfig {

  private static final int MAX_ATTEMPTS = 5;
  private static final Duration RETRY_DELAY = Duration.ofSeconds(3);

  // Redis 에 락을 저장하는 공급자
  @Bean
  public LockProvider lockProvider(RedisConnectionFactory connectionFactory) {
    return retrying(new RedisLockProvider(connectionFactory), RETRY_DELAY);
  }

  // 락 조회가 연결 오류로 실패하면 delay 마다 최대 MAX_ATTEMPTS 번(다른 파드가 쥔 락은 기다리지 않음)
  static LockProvider retrying(LockProvider delegate, Duration delay) {
    return config -> {
      for (int attempt = 1; ; attempt++) {
        try {
          return delegate.lock(config);
        } catch (DataAccessException e) {
          if (attempt >= MAX_ATTEMPTS) {
            throw e;
          }
          log.warn("락 조회 실패 {}/{}: name={}, error={}", attempt, MAX_ATTEMPTS, config.getName(), e.getMessage());
          pause(delay, e);
        }
      }
    };
  }

  private static void pause(Duration delay, DataAccessException cause) {
    try {
      Thread.sleep(delay);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw cause;
    }
  }
}
