package com.muscat.user.domain.user.repository;

import com.muscat.user.domain.user.entity.User;
import java.time.LocalDateTime;
import java.util.Optional;

public interface UserRepositoryCustom {

  // Keycloak ID 로 사용자 조회 (계정 정보 포함)
  Optional<User> findByKeycloakIdWithAccounts(String keycloakId);

  // 사용자 행을 잠그고 조회(인증 표시와 미인증 정리가 서로 기다림)
  Optional<User> findByIdWithLock(Long id);

  // 마지막 로그인 시각 한 칸만 갱신(바꾼 행 수)
  long updateLastLoginAt(Long id, LocalDateTime at);

  // 비밀번호 해시가 읽은 값 그대로일 때만 새 해시로(바뀐 행 수)
  long replacePasswordHash(Long id, String readHash, String newHash);
}
