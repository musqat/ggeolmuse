package com.muscat.user.domain.user.service;

import com.muscat.user.common.enums.type.UserRole;
import com.muscat.user.domain.user.entity.User;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

// 관리자의 사용자 관리
public interface UserAdminService {

  // 전체 사용자 목록 조회 (페이징)
  Page<User> getAllUsers(Pageable pageable);

  // 사용자 ID로 조회
  User findById(Long userId);

  // 사용자 역할 변경(Keycloak realm role 먼저, 다음 DB 역할, 자기 역할은 못 바꿈)
  User updateUserRole(Long userId, UserRole role, String actorKeycloakId);

  // 사용자 활성화/비활성화(자기 계정은 정지 못 함)
  User updateUserEnabled(Long userId, boolean enabled, String actorKeycloakId);

  // Admin: 강제 닉네임 변경
  User adminUpdateNickname(Long userId, String nickname);

  // 통계
  long countTotalUsers();

  long countActiveUsers();

  long countAdminUsers();
}
