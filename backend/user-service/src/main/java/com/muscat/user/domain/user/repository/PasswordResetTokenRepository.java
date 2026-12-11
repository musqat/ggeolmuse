package com.muscat.user.domain.user.repository;

import com.muscat.user.domain.user.entity.PasswordResetToken;
import com.muscat.user.domain.user.entity.User;
import java.time.LocalDateTime;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

// 비밀번호 재설정 토큰 Repository
@Repository
public interface PasswordResetTokenRepository extends JpaRepository<PasswordResetToken, Long>,
  PasswordResetTokenRepositoryCustom {

  // 사용자별 토큰 전체 삭제
  void deleteByUser(User user);

  // 기한이 지난 토큰 지우기
  @Transactional
  long deleteByExpiryDateBefore(LocalDateTime cutoff);
}
