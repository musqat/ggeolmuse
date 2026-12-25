package com.muscat.user.domain.user.service.support;

import java.time.Duration;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

/**
 * 탈퇴 · 정지한 사용자의 남은 access token 을 게이트웨이가 거부하도록 Redis 에 남기는 거부 목록(토큰 수명 15분 + 게이트웨이의 시계 허용 1분보다 길게).
 */
@Slf4j
@Service
public class RevokedSubjects {

  // 게이트웨이와 같은 키 앞부분
  static final String KEY_PREFIX = "revoked-sub:";

  private final StringRedisTemplate redisTemplate;
  private final Duration ttl;

  public RevokedSubjects(StringRedisTemplate redisTemplate,
                         @Value("${ggeolmuse.security.revoked-token-ttl:17m}") Duration ttl) {
    this.redisTemplate = redisTemplate;
    this.ttl = ttl;
  }

  // 남은 토큰 거부 시작(Redis 가 안 되면 로그만, 탈퇴 · 정지는 그대로)
  public void revoke(String keycloakId) {
    try {
      redisTemplate.opsForValue().set(KEY_PREFIX + keycloakId, "1", ttl);
    } catch (DataAccessException e) {
      log.warn("남은 토큰 거부 등록 실패: keycloakId={}", keycloakId, e);
    }
  }

  // 다시 활성화한 사용자의 거부 해제
  public void restore(String keycloakId) {
    try {
      redisTemplate.delete(KEY_PREFIX + keycloakId);
    } catch (DataAccessException e) {
      log.warn("남은 토큰 거부 해제 실패: keycloakId={}", keycloakId, e);
    }
  }
}
