package com.muscat.user.domain.user.repository;

import com.muscat.user.common.enums.type.UserRole;
import com.muscat.user.domain.user.entity.User;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface UserRepository extends JpaRepository<User, Long>, UserRepositoryCustom {

  // 이메일로 사용자 조회(대소문자 무시)
  Optional<User> findByEmailIgnoreCase(String email);

  // 이메일 중복 확인(대소문자 무시)
  boolean existsByEmailIgnoreCase(String email);

  // Keycloak ID로 사용자 조회
  Optional<User> findByKeycloakId(String keycloakId);

  // cutoff 전에 가입하고 아직 미인증인 사용자 100명 (id 순)
  List<User> findTop100ByEmailVerifiedFalseAndCreatedAtBeforeOrderByIdAsc(LocalDateTime cutoff);

  // 닉네임 중복 확인
  boolean existsByNickname(String nickname);

  // 관리자 API

  // 활성화된 사용자 수
  long countByEnabled(boolean enabled);

  // 특정 역할의 사용자 수
  long countByRole(UserRole role);
}
