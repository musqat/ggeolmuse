package com.muscat.user.domain.user.service.impl;

import com.muscat.user.common.enums.response.UserResponse;
import com.muscat.user.common.enums.type.UserRole;
import com.muscat.user.common.exception.KeycloakException;
import com.muscat.user.common.exception.UserException;
import com.muscat.user.domain.user.entity.User;
import com.muscat.user.domain.user.repository.UserRepository;
import com.muscat.user.domain.user.service.KeycloakService;
import com.muscat.user.domain.user.service.UserAdminService;
import com.muscat.user.domain.user.service.support.RevokedSubjects;
import java.util.Objects;
import java.util.function.Consumer;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

// 관리자의 사용자 조회 · 역할 · 활성 상태 변경
@Slf4j
@Service
@RequiredArgsConstructor
public class UserAdminServiceImpl implements UserAdminService {

  private final UserRepository userRepository;
  private final KeycloakService keycloakService;
  private final RevokedSubjects revokedSubjects;
  private final TransactionTemplate transactionTemplate;

  // 관리자 권한을 정하는 Keycloak realm role
  private static final String ADMIN_REALM_ROLE = "admin";

  @Override
  @Transactional(readOnly = true)
  public Page<User> getAllUsers(Pageable pageable) {
    return userRepository.findAll(pageable);
  }

  @Override
  @Transactional(readOnly = true)
  public User findById(Long userId) {
    return userRepository.findById(userId)
      .orElseThrow(() -> {
        log.warn("사용자 조회 실패 - ID 없음: {}", userId);
        return new UserException(UserResponse.USER_NOT_FOUND);
      });
  }

  @Override
  public User updateUserRole(Long userId, UserRole role, String actorKeycloakId) {
    User user = findById(userId);
    if (user.getKeycloakId().equals(actorKeycloakId)) {
      throw new UserException(UserResponse.CANNOT_CHANGE_OWN_ROLE);
    }

    log.info("사용자 역할 변경: userId={}, oldRole={}, newRole={}",
      userId, user.getRole(), role);

    if (role == UserRole.ADMIN) {
      keycloakService.assignRealmRole(user.getKeycloakId(), ADMIN_REALM_ROLE);
    } else {
      keycloakService.removeRealmRole(user.getKeycloakId(), ADMIN_REALM_ROLE);
      keycloakService.logoutUserSessions(user.getKeycloakId());
    }

    return updateLocked(userId, current -> current.changeRole(role));
  }

  // 잠가 다시 읽은 사용자에 change 만 저장(Keycloak 호출 중 바뀐 다른 칸 유지)
  private User updateLocked(Long userId, Consumer<User> change) {
    return Objects.requireNonNull(transactionTemplate.execute(status -> {
      User current = userRepository.findByIdWithLock(userId)
        .orElseThrow(() -> new UserException(UserResponse.USER_NOT_FOUND));
      change.accept(current);
      return userRepository.save(current);
    }));
  }

  @Override
  public User updateUserEnabled(Long userId, boolean enabled, String actorKeycloakId) {
    User user = findById(userId);
    if (!enabled && user.getKeycloakId().equals(actorKeycloakId)) {
      throw new UserException(UserResponse.CANNOT_DISABLE_OWN_ACCOUNT);
    }

    log.info("사용자 활성화 상태 변경: userId={}, oldEnabled={}, newEnabled={}",
      userId, user.isEnabled(), enabled);

    // Keycloak 도 비활성(이미 받은 refresh token 으로 새 토큰 발급 차단)
    try {
      keycloakService.setEnabled(user.getKeycloakId(), enabled);
    } catch (KeycloakException e) {
      log.error("Keycloak 활성화 상태 변경 실패: userId={}", userId, e);
      throw new UserException(UserResponse.INTERNAL_SERVER_ERROR);
    }

    User saved = updateLocked(userId, current -> current.changeEnabledStatus(enabled));
    // 정지하면 남은 access token 도 게이트웨이에서 거부, 다시 켜면 해제
    if (enabled) {
      revokedSubjects.restore(user.getKeycloakId());
    } else {
      revokedSubjects.revoke(user.getKeycloakId());
    }
    return saved;
  }

  @Override
  @Transactional(readOnly = true)
  public long countTotalUsers() {
    return userRepository.count();
  }

  @Override
  @Transactional(readOnly = true)
  public long countActiveUsers() {
    return userRepository.countByEnabled(true);
  }

  @Override
  @Transactional(readOnly = true)
  public long countAdminUsers() {
    return userRepository.countByRole(UserRole.ADMIN);
  }
}
