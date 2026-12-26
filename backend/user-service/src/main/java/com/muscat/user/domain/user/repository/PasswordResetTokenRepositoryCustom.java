package com.muscat.user.domain.user.repository;

import com.muscat.user.domain.user.entity.PasswordResetToken;
import java.util.Optional;

public interface PasswordResetTokenRepositoryCustom {

  // 토큰을 행 잠금으로 조회(사용자와 함께)
  Optional<PasswordResetToken> findByTokenWithUserForUpdate(String token);
}
