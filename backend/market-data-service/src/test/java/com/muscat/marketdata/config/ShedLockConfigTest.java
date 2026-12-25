package com.muscat.marketdata.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import net.javacrumbs.shedlock.core.LockConfiguration;
import net.javacrumbs.shedlock.core.LockProvider;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.RedisConnectionFailureException;

@DisplayName("스케줄 작업 락")
class ShedLockConfigTest {

  private static final LockConfiguration LOCK =
    new LockConfiguration(Instant.now(), "job", Duration.ofMinutes(1), Duration.ZERO);

  private final AtomicInteger calls = new AtomicInteger();

  // failures 번 연결에 실패한 뒤 result 를 돌려주는 락 공급자
  private LockProvider provider(int failures, boolean acquired) {
    LockProvider delegate = config -> {
      if (calls.incrementAndGet() <= failures) {
        throw new RedisConnectionFailureException("Unable to connect to Redis");
      }
      return acquired ? Optional.of(() -> {}) : Optional.empty();
    };
    return ShedLockConfig.retrying(delegate, Duration.ofMillis(1));
  }

  @Test
  @DisplayName("Redis 연결이 실패하면 다시 시도해 락을 얻는다")
  void retriesUntilConnected() {
    assertThat(provider(2, true).lock(LOCK)).isPresent();
    assertThat(calls).hasValue(3);
  }

  @Test
  @DisplayName("다른 파드가 락을 쥐고 있으면 다시 시도하지 않는다")
  void doesNotRetryWhenHeld() {
    assertThat(provider(0, false).lock(LOCK)).isEmpty();
    assertThat(calls).hasValue(1);
  }

  @Test
  @DisplayName("다섯 번 모두 연결에 실패하면 예외를 낸다")
  void givesUpAfterMaxAttempts() {
    LockProvider provider = provider(Integer.MAX_VALUE, true);

    assertThatThrownBy(() -> provider.lock(LOCK)).isInstanceOf(RedisConnectionFailureException.class);
    assertThat(calls).hasValue(5);
  }
}
