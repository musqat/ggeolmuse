package com.muscat.commonlib.idempotency;

import jakarta.persistence.Column;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.MappedSuperclass;
import java.time.LocalDateTime;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.jspecify.annotations.Nullable;

/**
 * 중복 요청 키 한 행의 공통 칸(키 · 처음 요청의 지문 · 만든 시각), 사용자 칸 · 테이블은 서비스 엔티티가 정함.
 */
@MappedSuperclass
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public abstract class IdempotencyRecordBase {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private @Nullable Long id;

  @Column(name = "idempotency_key", nullable = false, length = 64)
  private String idempotencyKey;

  @Column(nullable = false, length = 64)
  private String fingerprint;

  @Column(nullable = false)
  private LocalDateTime createdAt;

  protected IdempotencyRecordBase(String idempotencyKey, String fingerprint, LocalDateTime createdAt) {
    this.idempotencyKey = idempotencyKey;
    this.fingerprint = fingerprint;
    this.createdAt = createdAt;
  }
}
