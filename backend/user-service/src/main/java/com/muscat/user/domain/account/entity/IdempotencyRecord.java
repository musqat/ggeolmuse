package com.muscat.user.domain.account.entity;

import com.muscat.commonlib.idempotency.IdempotencyRecordBase;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.time.LocalDateTime;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

// 입금 · 환전에 실려 온 중복 요청 키(사용자 · 키마다 한 행, 처음 요청의 지문)
@Entity
@Table(name = "idempotency_keys", uniqueConstraints = @UniqueConstraint(
  name = "uk_idempotency_keys_user_key", columnNames = {"user_id", "idempotency_key"}))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class IdempotencyRecord extends IdempotencyRecordBase {

  @Column(name = "user_id", nullable = false)
  private Long userId;

  private IdempotencyRecord(Long userId, String idempotencyKey, String fingerprint, LocalDateTime createdAt) {
    super(idempotencyKey, fingerprint, createdAt);
    this.userId = userId;
  }

  public static IdempotencyRecord of(Long userId, String idempotencyKey, String fingerprint, LocalDateTime createdAt) {
    return new IdempotencyRecord(userId, idempotencyKey, fingerprint, createdAt);
  }
}
