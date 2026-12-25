package com.muscat.user.domain.user.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import com.muscat.user.common.enums.response.KeycloakResponse;
import com.muscat.user.common.enums.response.UserResponse;
import com.muscat.user.common.enums.type.AuthType;
import com.muscat.user.common.enums.type.UserRole;
import com.muscat.user.common.exception.KeycloakException;
import com.muscat.user.common.exception.UserException;
import com.muscat.user.domain.user.entity.User;
import com.muscat.user.domain.user.repository.UserRepository;
import com.muscat.user.domain.user.service.KeycloakService;
import com.muscat.user.domain.user.service.support.RevokedSubjects;
import java.sql.SQLException;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import org.hibernate.exception.ConstraintViolationException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;

@ExtendWith(MockitoExtension.class)
@DisplayName("관리자 사용자 관리 단위 테스트")
class UserAdminServiceImplTest {

  @Mock
  private UserRepository userRepository;

  @Mock
  private KeycloakService keycloakService;

  @Mock
  private RevokedSubjects revokedSubjects;

  @InjectMocks
  private UserAdminServiceImpl userAdminService;

  private String testEmail;
  private String testPassword;
  private String testNickname;
  private String keycloakId;
  private User testUser;

  @BeforeEach
  void setUp() {
    testEmail = "test@example.com";
    testPassword = "password123";
    testNickname = "TestUser";
    keycloakId = "keycloak-123";

    testUser = User.builder()
      .id(1L)
      .email(testEmail)
      .nickname(testNickname)
      .keycloakId(keycloakId)
      .passwordHash("$2a$10$encodedPassword")
      .provider(AuthType.LOCAL)
      .role(UserRole.USER)
      .emailVerified(true)
      .enabled(true)
      .build();

  }

  @Nested
  @DisplayName("관리자 API 테스트")
  class AdminApiTests {

    @Test
    @DisplayName("모든 사용자를 페이지네이션으로 조회한다")
    void getAllUsers_Success() {
      // given
      Pageable pageable = PageRequest.of(0, 10);
      List<User> users = Arrays.asList(testUser, testUser);
      Page<User> userPage = new PageImpl<>(users, pageable, 2);

      given(userRepository.findAll(pageable)).willReturn(userPage);

      // when
      Page<User> result = userAdminService.getAllUsers(pageable);

      // then
      assertThat(result.getContent()).hasSize(2);
      assertThat(result.getTotalElements()).isEqualTo(2);
      verify(userRepository).findAll(pageable);
    }

    @Test
    @DisplayName("사용자 ID로 조회한다")
    void findById_Success() {
      // given
      Long userId = 1L;
      given(userRepository.findById(userId)).willReturn(Optional.of(testUser));

      // when
      User result = userAdminService.findById(userId);

      // then
      assertThat(result).isNotNull();
      assertThat(result.getId()).isEqualTo(userId);
      verify(userRepository).findById(userId);
    }

    @Test
    @DisplayName("존재하지 않는 ID로 조회 시 예외가 발생한다")
    void findById_NotFound_ThrowsException() {
      // given
      Long userId = 999L;
      given(userRepository.findById(userId)).willReturn(Optional.empty());

      // when & then
      assertThatThrownBy(() ->
        userAdminService.findById(userId)
      ).isInstanceOf(UserException.class)
        .hasMessage(UserResponse.USER_NOT_FOUND.getMessage());
    }

    @Test
    @DisplayName("관리자로 승격하면 Keycloak admin 역할을 부여한 뒤 저장한다")
    void updateUserRole_Promote_AssignsThenSaves() {
      given(userRepository.findById(1L)).willReturn(Optional.of(testUser));
      given(userRepository.save(testUser)).willReturn(testUser);

      User result = userAdminService.updateUserRole(1L, UserRole.ADMIN, "kc-admin");

      assertThat(result.getRole()).isEqualTo(UserRole.ADMIN);
      InOrder order = inOrder(keycloakService, userRepository);
      order.verify(keycloakService).assignRealmRole(keycloakId, "admin");
      order.verify(userRepository).save(testUser);
    }

    @Test
    @DisplayName("사용자로 강등하면 admin 역할을 해제하고 세션을 종료한 뒤 저장한다")
    void updateUserRole_Demote_RemovesLogsOutThenSaves() {
      testUser.changeRole(UserRole.ADMIN);
      given(userRepository.findById(1L)).willReturn(Optional.of(testUser));
      given(userRepository.save(testUser)).willReturn(testUser);

      User result = userAdminService.updateUserRole(1L, UserRole.USER, "kc-admin");

      assertThat(result.getRole()).isEqualTo(UserRole.USER);
      InOrder order = inOrder(keycloakService, userRepository);
      order.verify(keycloakService).removeRealmRole(keycloakId, "admin");
      order.verify(keycloakService).logoutUserSessions(keycloakId);
      order.verify(userRepository).save(testUser);
    }

    @Test
    @DisplayName("Keycloak 역할 해제 실패 시 DB 역할을 바꾸지 않는다")
    void updateUserRole_KeycloakFails_KeepsRole() {
      testUser.changeRole(UserRole.ADMIN);
      given(userRepository.findById(1L)).willReturn(Optional.of(testUser));
      willThrow(new KeycloakException(KeycloakResponse.API_ERROR)).given(keycloakService).removeRealmRole(keycloakId, "admin");

      assertThatThrownBy(() -> userAdminService.updateUserRole(1L, UserRole.USER, "kc-admin"))
        .isInstanceOf(KeycloakException.class);
      assertThat(testUser.getRole()).isEqualTo(UserRole.ADMIN);
      verify(keycloakService, never()).logoutUserSessions(anyString());
      verify(userRepository, never()).save(any());
    }

    @Test
    @DisplayName("세션 종료 실패 시 DB 역할을 바꾸지 않는다")
    void updateUserRole_LogoutFails_KeepsRole() {
      testUser.changeRole(UserRole.ADMIN);
      given(userRepository.findById(1L)).willReturn(Optional.of(testUser));
      willThrow(new KeycloakException(KeycloakResponse.API_ERROR)).given(keycloakService).logoutUserSessions(keycloakId);

      assertThatThrownBy(() -> userAdminService.updateUserRole(1L, UserRole.USER, "kc-admin"))
        .isInstanceOf(KeycloakException.class);
      assertThat(testUser.getRole()).isEqualTo(UserRole.ADMIN);
      verify(userRepository, never()).save(any());
    }

    @Test
    @DisplayName("관리자는 자기 역할을 바꿀 수 없다")
    void updateUserRole_Self_Rejected() {
      given(userRepository.findById(1L)).willReturn(Optional.of(testUser));

      assertThatThrownBy(() -> userAdminService.updateUserRole(1L, UserRole.USER, keycloakId))
        .isInstanceOf(UserException.class)
        .hasMessage(UserResponse.CANNOT_CHANGE_OWN_ROLE.getMessage());
      verifyNoInteractions(keycloakService);
      verify(userRepository, never()).save(any());
    }

    @Test
    @DisplayName("사용자 활성화 상태를 변경한다")
    void updateUserEnabled_Success() {
      // given
      Long userId = 1L;
      boolean newStatus = false;

      given(userRepository.findById(userId)).willReturn(Optional.of(testUser));
      given(userRepository.save(testUser)).willReturn(testUser);

      // when
      User result = userAdminService.updateUserEnabled(userId, newStatus, "kc-admin");

      // then
      assertThat(result.isEnabled()).isFalse();
      verify(keycloakService).setEnabled(keycloakId, false);
      verify(userRepository).save(testUser);
      verify(revokedSubjects).revoke(keycloakId);
    }

    @Test
    @DisplayName("관리자는 자기 계정을 정지할 수 없다")
    void updateUserEnabled_Self_Rejected() {
      given(userRepository.findById(1L)).willReturn(Optional.of(testUser));

      assertThatThrownBy(() -> userAdminService.updateUserEnabled(1L, false, keycloakId))
        .isInstanceOf(UserException.class)
        .hasMessage(UserResponse.CANNOT_DISABLE_OWN_ACCOUNT.getMessage());
      verifyNoInteractions(keycloakService, revokedSubjects);
      verify(userRepository, never()).save(any());
    }

    @Test
    @DisplayName("다시 활성화하면 남은 토큰 거부 목록에서 지운다")
    void updateUserEnabled_Enable_Restores() {
      given(userRepository.findById(1L)).willReturn(Optional.of(testUser));
      given(userRepository.save(testUser)).willReturn(testUser);

      userAdminService.updateUserEnabled(1L, true, "kc-admin");

      verify(revokedSubjects).restore(keycloakId);
      verify(revokedSubjects, never()).revoke(any());
    }

    @Test
    @DisplayName("Keycloak 활성 상태 변경이 실패하면 DB 도 그대로 둔다")
    void updateUserEnabled_KeycloakFailure_KeepsLocal() {
      given(userRepository.findById(1L)).willReturn(Optional.of(testUser));
      doThrow(new KeycloakException(KeycloakResponse.API_ERROR)).when(keycloakService).setEnabled(keycloakId, false);

      assertThatThrownBy(() -> userAdminService.updateUserEnabled(1L, false, "kc-admin"))
        .isInstanceOf(UserException.class)
        .hasMessage(UserResponse.INTERNAL_SERVER_ERROR.getMessage());

      assertThat(testUser.isEnabled()).isTrue();
      verify(userRepository, never()).save(any());
      verify(revokedSubjects, never()).revoke(any());
    }

    @Test
    @DisplayName("전체 사용자 수를 조회한다")
    void countTotalUsers_Success() {
      // given
      given(userRepository.count()).willReturn(100L);

      // when
      long result = userAdminService.countTotalUsers();

      // then
      assertThat(result).isEqualTo(100L);
      verify(userRepository).count();
    }

    @Test
    @DisplayName("활성 사용자 수를 조회한다")
    void countActiveUsers_Success() {
      // given
      given(userRepository.countByEnabled(true)).willReturn(85L);

      // when
      long result = userAdminService.countActiveUsers();

      // then
      assertThat(result).isEqualTo(85L);
      verify(userRepository).countByEnabled(true);
    }

    @Test
    @DisplayName("관리자 수를 조회한다")
    void countAdminUsers_Success() {
      // given
      given(userRepository.countByRole(UserRole.ADMIN)).willReturn(5L);

      // when
      long result = userAdminService.countAdminUsers();

      // then
      assertThat(result).isEqualTo(5L);
      verify(userRepository).countByRole(UserRole.ADMIN);
    }

    @Test
    @DisplayName("관리자가 사용자 닉네임을 변경한다")
    void adminUpdateNickname_Success() {
      // given
      Long userId = 1L;
      String newNickname = "AdminChanged";

      given(userRepository.findById(userId)).willReturn(Optional.of(testUser));
      given(userRepository.save(testUser)).willReturn(testUser);

      // when
      User result = userAdminService.adminUpdateNickname(userId, newNickname);

      // then
      assertThat(result.getNickname()).isEqualTo(newNickname);
      verify(userRepository).save(testUser);
    }

    @Test
    @DisplayName("관리자도 다른 사용자가 쓰는 닉네임으로는 바꾸지 못한다")
    void adminUpdateNickname_TakenByOther_Rejected() {
      given(userRepository.findById(1L)).willReturn(Optional.of(testUser));
      given(userRepository.existsByNickname("Taken")).willReturn(true);

      assertThatThrownBy(() -> userAdminService.adminUpdateNickname(1L, "Taken"))
        .isInstanceOf(UserException.class)
        .hasMessage(UserResponse.NICKNAME_ALREADY_EXISTS.getMessage());
      verify(userRepository, never()).save(any(User.class));
    }

    @Test
    @DisplayName("관리자가 지금 닉네임 그대로 저장하면 중복으로 보지 않는다")
    void adminUpdateNickname_SameNickname_Saves() {
      given(userRepository.findById(1L)).willReturn(Optional.of(testUser));
      given(userRepository.save(testUser)).willReturn(testUser);

      userAdminService.adminUpdateNickname(1L, testNickname);

      verify(userRepository, never()).existsByNickname(anyString());
      verify(userRepository).save(testUser);
    }

    @Test
    @DisplayName("닉네임 확인을 지나 동시에 저장돼 유일 제약에 걸려도 닉네임 중복으로 답한다")
    void adminUpdateNickname_NicknameRace_Duplicate() {
      given(userRepository.findById(1L)).willReturn(Optional.of(testUser));
      given(userRepository.existsByNickname("NewNick")).willReturn(false);
      given(userRepository.save(testUser)).willReturn(testUser);
      willThrow(uniqueViolation("uk_users_nickname")).given(userRepository).flush();

      assertThatThrownBy(() -> userAdminService.adminUpdateNickname(1L, "NewNick"))
        .isInstanceOf(UserException.class)
        .hasMessage(UserResponse.NICKNAME_ALREADY_EXISTS.getMessage());
    }

    @Test
    @DisplayName("닉네임이 아닌 유일 제약 위반은 그 예외가 그대로 난다")
    void adminUpdateNickname_OtherViolation_Propagates() {
      given(userRepository.findById(1L)).willReturn(Optional.of(testUser));
      given(userRepository.save(testUser)).willReturn(testUser);
      DataIntegrityViolationException failure = uniqueViolation("uk_users_email");
      willThrow(failure).given(userRepository).flush();

      assertThatThrownBy(() -> userAdminService.adminUpdateNickname(1L, "NewNick")).isSameAs(failure);
    }
  }

  // 그 이름의 유일 제약 위반
  private static DataIntegrityViolationException uniqueViolation(String constraint) {
    return new DataIntegrityViolationException("dup",
      new ConstraintViolationException("dup", new SQLException("dup", "23505"), constraint));
  }
}
