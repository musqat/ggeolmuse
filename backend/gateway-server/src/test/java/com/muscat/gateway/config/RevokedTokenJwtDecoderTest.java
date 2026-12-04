package com.muscat.gateway.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.ReactiveJwtDecoder;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

@DisplayName("탈퇴 · 정지한 사용자의 남은 토큰 거부")
class RevokedTokenJwtDecoderTest {

  private ReactiveStringRedisTemplate redis;
  private ReactiveJwtDecoder decoder;

  @BeforeEach
  void setUp() {
    Jwt jwt = Jwt.withTokenValue("t").header("alg", "none").subject("kc-1").build();
    ReactiveJwtDecoder delegate = token -> Mono.just(jwt);
    redis = mock(ReactiveStringRedisTemplate.class);
    decoder = new RevokedTokenJwtDecoder(delegate, redis);
  }

  @Test
  @DisplayName("거부 목록에 없는 사용자의 토큰은 그대로 통과한다")
  void notRevokedPasses() {
    given(redis.hasKey("revoked-sub:kc-1")).willReturn(Mono.just(false));

    StepVerifier.create(decoder.decode("t")).expectNextMatches(jwt -> "kc-1".equals(jwt.getSubject())).verifyComplete();
  }

  @Test
  @DisplayName("탈퇴 · 정지한 사용자의 토큰은 잘못된 토큰으로 거부한다")
  void revokedRejected() {
    given(redis.hasKey("revoked-sub:kc-1")).willReturn(Mono.just(true));

    StepVerifier.create(decoder.decode("t")).expectErrorSatisfies(e -> assertThat(e).isInstanceOf(RevokedTokenException.class).isInstanceOf(BadJwtException.class)
      .hasMessage("revoked token")).verify();
  }

  @Test
  @DisplayName("Redis 가 안 되면 서명 · 만료 검사만으로 통과시킨다")
  void redisFailurePasses() {
    given(redis.hasKey("revoked-sub:kc-1")).willReturn(Mono.error(new RedisConnectionFailureException("down")));

    StepVerifier.create(decoder.decode("t")).expectNextCount(1).verifyComplete();
  }
}
