package com.muscat.commonlib.idempotency;

import java.time.Duration;
import java.time.LocalDateTime;

/**
 * 하루 지난 중복 요청 키 지우기(서비스의 스케줄 작업이 잠금 · 트랜잭션 안에서 부름).
 */
public final class ExpiredIdempotencyKeys {

  // 같은 키로 다시 보내 처음 결과를 받을 수 있는 시간
  public static final Duration RETENTION = Duration.ofDays(1);

  private ExpiredIdempotencyKeys() {
  }

  // 지운 행의 DELETE 를 돌아가기 전에 실행하고 지운 수
  public static long delete(IdempotencyRecordRepositoryBase<?, ?> repository, LocalDateTime now) {
    long deleted = repository.deleteByCreatedAtBefore(now.minus(RETENTION));
    repository.flush();
    return deleted;
  }
}
