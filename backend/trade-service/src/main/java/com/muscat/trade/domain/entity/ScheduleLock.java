package com.muscat.trade.domain.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDateTime;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.Immutable;

// 스케줄 작업 잠금(ShedLock 이 쓰는 shedlock 테이블, 읽기 전용)
@Entity
@Immutable
@Table(name = "shedlock")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ScheduleLock {

  @Id
  @Column(length = 64)
  private String name;

  // 잠금이 풀리는 시각(UTC)
  @Column(nullable = false)
  private LocalDateTime lockUntil;

  @Column(nullable = false)
  private LocalDateTime lockedAt;

  @Column(nullable = false)
  private String lockedBy;
}
