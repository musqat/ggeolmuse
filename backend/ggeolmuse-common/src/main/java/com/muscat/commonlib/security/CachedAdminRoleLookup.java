package com.muscat.commonlib.security;

import com.muscat.commonlib.exception.BusinessException;
import com.muscat.commonlib.exception.CommonResponse;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 관리자 역할 조회 결과를 짧게 기억하고, 연달아 실패하면 잠시 부르지 않고 바로 실패하는 조회기.
 */
public class CachedAdminRoleLookup implements AdminRoleLookup {

  // 역할을 내린 뒤 남은 토큰이 통과할 수 있는 최대 시간
  static final Duration TTL = Duration.ofSeconds(30);
  static final int FAILURE_THRESHOLD = 5;
  static final Duration OPEN_FOR = Duration.ofSeconds(30);
  // 오래된 항목을 지우는 기억 개수 상한
  private static final int MAX_ENTRIES = 1000;

  private final AdminRoleLookup delegate;
  private final Clock clock;
  private final Map<String, Entry> cache = new ConcurrentHashMap<>();
  private int consecutiveFailures;
  private Instant openUntil = Instant.MIN;

  public CachedAdminRoleLookup(AdminRoleLookup delegate, Clock clock) {
    this.delegate = delegate;
    this.clock = clock;
  }

  public CachedAdminRoleLookup(AdminRoleLookup delegate) {
    this(delegate, Clock.systemUTC());
  }

  @Override
  public boolean isActiveAdmin(String keycloakId) {
    Instant now = clock.instant();
    Entry cached = cache.get(keycloakId);
    if (cached != null && now.isBefore(cached.until())) {
      return cached.admin();
    }
    synchronized (this) {
      if (now.isBefore(openUntil)) {
        throw new BusinessException(CommonResponse.ADMIN_ROLE_UNAVAILABLE);
      }
    }
    boolean admin;
    try {
      admin = delegate.isActiveAdmin(keycloakId);
    } catch (RuntimeException e) {
      synchronized (this) {
        if (++consecutiveFailures >= FAILURE_THRESHOLD) {
          openUntil = now.plus(OPEN_FOR);
          consecutiveFailures = 0;
        }
      }
      throw e;
    }
    synchronized (this) {
      consecutiveFailures = 0;
    }
    if (cache.size() >= MAX_ENTRIES) {
      cache.clear();
    }
    cache.put(keycloakId, new Entry(admin, now.plus(TTL)));
    return admin;
  }

  private record Entry(boolean admin, Instant until) {
  }
}
