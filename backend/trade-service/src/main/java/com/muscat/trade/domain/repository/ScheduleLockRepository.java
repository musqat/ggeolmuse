package com.muscat.trade.domain.repository;

import java.time.LocalDateTime;

// 스케줄 작업 잠금 조회(잡고 푸는 것은 ShedLock)
public interface ScheduleLockRepository {

  // nowUtc 에 잠금이 잡혀 있는지
  boolean isHeld(String name, LocalDateTime nowUtc);
}
