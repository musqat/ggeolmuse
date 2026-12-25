package com.muscat.user.domain.user.service.support;

import java.time.Duration;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

// 메일 종류마다 1분 1번(파드가 여럿이어도 같은 한도를 보게 Redis 에 둠)
@Slf4j
@Service
public class RateLimitService {

  private static final String KEY_PREFIX = "ratelimit:mail:";
  private static final Duration RATE_LIMIT = Duration.ofMinutes(1);

  private final StringRedisTemplate redisTemplate;

  // 메일 종류(종류마다 따로 셈)
  public enum Mail {
    VERIFICATION("verify"),
    PASSWORD_RESET("reset");

    private final String key;

    Mail(String key) {
      this.key = key;
    }
  }

  public RateLimitService(StringRedisTemplate redisTemplate) {
    this.redisTemplate = redisTemplate;
  }

  /**
   * Rate limit 체크 및 기록(키가 없을 때만 1분짜리 키를 두고 통과)
   */
  public boolean tryAcquire(Mail kind, String email) {
    try {
      Boolean acquired = redisTemplate.opsForValue().setIfAbsent(key(kind, email), "1", RATE_LIMIT);
      if (Boolean.TRUE.equals(acquired)) {
        return true;
      }
      log.warn("Rate limit exceeded for email: {}", email);
      return false;
    } catch (DataAccessException e) {
      // Redis 가 잠깐 안 될 때는 통과(메일 재발송 · 재설정까지 막지 않음, 게이트웨이도 IP 로 따로 제한)
      log.warn("Rate limit 확인 실패, 통과시킴: email={}, error={}", email, e.getMessage());
      return true;
    }
  }

  /**
   * 남은 대기 시간(초)
   */
  public long getRemainingWaitSeconds(Mail kind, String email) {
    try {
      Long ttl = redisTemplate.getExpire(key(kind, email), TimeUnit.SECONDS);
      return ttl != null && ttl > 0 ? ttl : 0;
    } catch (DataAccessException e) {
      log.warn("Rate limit 대기 시간 확인 실패: email={}, error={}", email, e.getMessage());
      return 0;
    }
  }

  // 대소문자 · 앞뒤 공백만 다른 이메일은 같은 키
  private static String key(Mail kind, String email) {
    return KEY_PREFIX + kind.key + ":" + email.strip().toLowerCase(Locale.ROOT);
  }
}
