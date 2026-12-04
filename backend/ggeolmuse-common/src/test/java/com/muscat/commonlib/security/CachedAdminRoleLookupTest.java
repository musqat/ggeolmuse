package com.muscat.commonlib.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.muscat.commonlib.exception.BusinessException;
import com.muscat.commonlib.exception.CommonResponse;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("관리자 역할 조회의 짧은 캐시 · 연속 실패 차단")
class CachedAdminRoleLookupTest {

  // 테스트마다 시각을 앞으로 옮기는 시계
  private static final class MovableClock extends Clock {
    private Instant now = Instant.parse("2026-12-02T00:00:00Z");

    void advance(Duration d) {
      now = now.plus(d);
    }

    @Override
    public ZoneOffset getZone() {
      return ZoneOffset.UTC;
    }

    @Override
    public Clock withZone(java.time.ZoneId zone) {
      return this;
    }

    @Override
    public Instant instant() {
      return now;
    }
  }

  @Test
  @DisplayName("30초 안의 같은 사용자 조회는 user-service 를 다시 부르지 않고, 지나면 다시 부른다")
  void cachesResultForTtl() {
    AtomicInteger calls = new AtomicInteger();
    MovableClock clock = new MovableClock();
    AdminRoleLookup lookup = new CachedAdminRoleLookup(id -> {
      calls.incrementAndGet();
      return true;
    }, clock);

    assertThat(lookup.isActiveAdmin("kc-1")).isTrue();
    clock.advance(Duration.ofSeconds(29));
    assertThat(lookup.isActiveAdmin("kc-1")).isTrue();
    assertThat(calls).hasValue(1);

    clock.advance(Duration.ofSeconds(2));
    lookup.isActiveAdmin("kc-1");
    assertThat(calls).hasValue(2);
  }

  @Test
  @DisplayName("관리자가 아니라는 답도 같은 시간 동안 기억한다")
  void cachesNegative() {
    AtomicInteger calls = new AtomicInteger();
    AdminRoleLookup lookup = new CachedAdminRoleLookup(id -> {
      calls.incrementAndGet();
      return false;
    }, new MovableClock());

    assertThat(lookup.isActiveAdmin("kc-2")).isFalse();
    assertThat(lookup.isActiveAdmin("kc-2")).isFalse();
    assertThat(calls).hasValue(1);
  }

  @Test
  @DisplayName("다섯 번 연달아 실패하면 30초 동안 부르지 않고 바로 실패하고, 지나면 다시 부른다")
  void opensAfterConsecutiveFailures() {
    AtomicInteger calls = new AtomicInteger();
    MovableClock clock = new MovableClock();
    AdminRoleLookup lookup = new CachedAdminRoleLookup(id -> {
      calls.incrementAndGet();
      throw new IllegalStateException("user-service down");
    }, clock);

    for (int i = 0; i < 5; i++) {
      assertThatThrownBy(() -> lookup.isActiveAdmin("kc-" + calls.get())).isInstanceOf(IllegalStateException.class);
    }
    assertThatThrownBy(() -> lookup.isActiveAdmin("kc-x")).isInstanceOf(BusinessException.class)
      .extracting("code").isEqualTo(CommonResponse.ADMIN_ROLE_UNAVAILABLE);
    assertThat(calls).hasValue(5);

    clock.advance(Duration.ofSeconds(31));
    assertThatThrownBy(() -> lookup.isActiveAdmin("kc-x")).hasMessage("user-service down");
    assertThat(calls).hasValue(6);
  }

  @Test
  @DisplayName("한 번 성공하면 연속 실패 수를 다시 센다")
  void successResetsFailures() {
    AtomicInteger calls = new AtomicInteger();
    AdminRoleLookup lookup = new CachedAdminRoleLookup(id -> {
      if (calls.incrementAndGet() % 4 == 0) {
        return true;
      }
      throw new IllegalStateException("flaky");
    }, new MovableClock());

    for (int i = 0; i < 8; i++) {
      try {
        lookup.isActiveAdmin("kc-" + i);
      } catch (IllegalStateException ignored) {
        // 세 번 실패 뒤 한 번 성공이 되풀이
      }
    }
    assertThat(calls).hasValue(8);
  }
}
