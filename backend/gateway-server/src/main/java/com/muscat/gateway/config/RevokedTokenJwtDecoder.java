package com.muscat.gateway.config;

import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.ReactiveJwtDecoder;
import reactor.core.publisher.Mono;

/**
 * 검증한 토큰의 사용자가 탈퇴 · 정지로 거부 목록(Redis 의 revoked-sub:&lt;sub&gt;)에 있으면 거부하는 디코더.
 */
@Slf4j
public class RevokedTokenJwtDecoder implements ReactiveJwtDecoder {

  static final String KEY_PREFIX = "revoked-sub:";

  private final ReactiveJwtDecoder delegate;
  private final ReactiveStringRedisTemplate redis;

  public RevokedTokenJwtDecoder(ReactiveJwtDecoder delegate, ReactiveStringRedisTemplate redis) {
    this.delegate = delegate;
    this.redis = redis;
  }

  // Redis 가 안 되면 서명 · 만료 · iss · azp 검사만으로 통과
  @Override
  public Mono<Jwt> decode(String token) {
    return delegate.decode(token).flatMap(jwt -> redis.hasKey(KEY_PREFIX + jwt.getSubject())
      .onErrorResume(e -> {
        log.warn("남은 토큰 거부 목록 조회 실패, 통과: {}", e.getMessage());
        return Mono.just(false);
      })
      .flatMap(revoked -> Boolean.TRUE.equals(revoked)
        ? Mono.error(new BadJwtException("탈퇴 · 정지한 사용자의 토큰"))
        : Mono.just(jwt)));
  }
}
