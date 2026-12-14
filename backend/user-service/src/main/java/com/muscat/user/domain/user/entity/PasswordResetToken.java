package com.muscat.user.domain.user.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.LocalDateTime;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.CreationTimestamp;

// 비밀번호 재설정 토큰(30분 유효)
@Entity
@Table(name = "password_reset_tokens")
@Getter
@NoArgsConstructor
public class PasswordResetToken {
  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id; // PK

  @Column(nullable = false, unique = true)
  private String token; // 비밀번호 재설정 토큰

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "user_id", nullable = false)
  private User user; // 연결된 사용자

  @CreationTimestamp
  private LocalDateTime createdAt; // 생성일시

  @Column(nullable = false)
  private LocalDateTime expiryDate; // 만료일시 (30분)

  @Column(nullable = false)
  private boolean used = false; // 사용 여부 (한 번 사용하면 재사용 불가)

  // 메일로 보낸 토큰의 SHA-256 으로 만든 새 토큰
  public static PasswordResetToken issue(User user, String tokenHash, LocalDateTime expiryDate) {
    PasswordResetToken issued = new PasswordResetToken();
    issued.user = user;
    issued.token = tokenHash;
    issued.expiryDate = expiryDate;
    return issued;
  }

  public boolean isExpired(LocalDateTime now) {
    return now.isAfter(expiryDate);
  }

  /**
   * 토큰 유효성 검증 (만료 + 사용 여부)
   */
  public boolean isValid(LocalDateTime now) {
    return !isExpired(now) && !used;
  }

  /**
   * 토큰 사용 처리
   */
  public void markAsUsed() {
    this.used = true;
  }

  // Keycloak 변경이 실패하면 다시 쓸 수 있게 되돌림
  public void reopen() {
    this.used = false;
  }
}
