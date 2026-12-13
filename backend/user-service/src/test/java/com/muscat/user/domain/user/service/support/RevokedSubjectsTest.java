package com.muscat.user.domain.user.service.support;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import java.time.Duration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

@DisplayName("탈퇴 · 정지한 사용자의 남은 토큰 거부 목록 (Redis)")
class RevokedSubjectsTest {

  private static final Duration TTL = Duration.ofMinutes(15);

  private StringRedisTemplate redisTemplate;
  private ValueOperations<String, String> values;
  private RevokedSubjects revokedSubjects;

  @BeforeEach
  @SuppressWarnings("unchecked")
  void setUp() {
    redisTemplate = mock(StringRedisTemplate.class);
    values = mock(ValueOperations.class);
    given(redisTemplate.opsForValue()).willReturn(values);
    revokedSubjects = new RevokedSubjects(redisTemplate, TTL);
  }

  @Test
  @DisplayName("거부할 사용자는 토큰 수명 동안 revoked-sub:<sub> 로 남긴다")
  void revokeKeepsSubjectForTokenLifetime() {
    revokedSubjects.revoke("kc-1");

    verify(values).set("revoked-sub:kc-1", "1", TTL);
  }

  @Test
  @DisplayName("다시 활성화한 사용자는 목록에서 지운다")
  void restoreRemovesSubject() {
    revokedSubjects.restore("kc-1");

    verify(redisTemplate).delete("revoked-sub:kc-1");
  }

  @Test
  @DisplayName("Redis 가 안 되면 로그만 남기고 탈퇴 · 정지는 그대로 진행한다")
  void redisFailureDoesNotBreakCaller() {
    willThrow(new RedisConnectionFailureException("down")).given(values).set("revoked-sub:kc-1", "1", TTL);
    willThrow(new RedisConnectionFailureException("down")).given(redisTemplate).delete("revoked-sub:kc-1");

    assertThatCode(() -> revokedSubjects.revoke("kc-1")).doesNotThrowAnyException();
    assertThatCode(() -> revokedSubjects.restore("kc-1")).doesNotThrowAnyException();
  }
}
