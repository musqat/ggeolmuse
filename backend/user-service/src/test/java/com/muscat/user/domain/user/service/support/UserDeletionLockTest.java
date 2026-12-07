package com.muscat.user.domain.user.service.support;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import com.muscat.user.config.ShedLockConfig;
import com.muscat.user.domain.user.entity.UserDeletion;
import com.muscat.user.domain.user.port.UserEventPort;
import com.muscat.user.domain.user.repository.UserDeletionRepository;
import com.muscat.user.domain.user.service.KeycloakService;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SimpleDriverDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.testcontainers.jdbc.ContainerDatabaseDriver;

// 잠금 테이블 마이그레이션 · ShedLock 설정 · 탈퇴 정리를 같이 띄운 잠금 동작
@SpringJUnitConfig(classes = {ShedLockConfig.class, UserDeletionCleaner.class, UserDeletionLockTest.Beans.class})
@DisplayName("탈퇴 정리 잠금")
class UserDeletionLockTest {

  // 설정 어노테이션 없는 빈 정의(서비스의 @ComponentScan 에 안 걸리게)
  static class Beans {

    @Bean
    DataSource dataSource() {
      DataSource dataSource = new SimpleDriverDataSource(new ContainerDatabaseDriver(),
        "jdbc:tc:postgresql:15.20-alpine:///shedlock?TC_DAEMON=true");
      new ResourceDatabasePopulator(new ClassPathResource("db/migration/V14__Create_Shedlock.sql")).execute(dataSource);
      return dataSource;
    }

    @Bean
    Clock clock() {
      return Clock.systemDefaultZone();
    }
  }

  @MockitoBean
  private UserDeletionRepository userDeletionRepository;

  @MockitoBean
  private UserEventPort userEventPort;

  @MockitoBean
  private KeycloakService keycloakService;

  @Autowired
  private UserDeletionCleaner cleaner;

  @Autowired
  private DataSource dataSource;

  private JdbcTemplate jdbc;

  // 잠금 행은 지우지 않고 만료시킴(ShedLock 이 있는 행을 기억해 UPDATE 로만 잡음, 사용자 칸 잠금 포함)
  @BeforeEach
  void setUp() {
    jdbc = new JdbcTemplate(dataSource);
    jdbc.update("UPDATE shedlock SET lock_until = CURRENT_TIMESTAMP - INTERVAL '1 day', locked_by = 'expired'");
    upsertLock(UserDeletionCleaner.LOCK_NAME, "- INTERVAL '1 day'", "expired");
  }

  private void holdLockOnOtherPod() {
    jdbc.update("UPDATE shedlock SET lock_until = CURRENT_TIMESTAMP + INTERVAL '1 day', locked_by = ? WHERE name = ?",
      "other-pod", UserDeletionCleaner.LOCK_NAME);
  }

  // 다른 파드가 그 사용자 칸의 정리 잠금을 가짐
  private void holdUserLockOnOtherPod(String keycloakId) {
    upsertLock(UserDeletionCleaner.userLockName(keycloakId), "+ INTERVAL '1 day'", "other-pod");
  }

  // 잠금 행을 넣거나 바꿈(만료 시각은 DB 현재 시각 기준)
  private void upsertLock(String name, String untilOffset, String lockedBy) {
    jdbc.update("INSERT INTO shedlock (name, lock_until, locked_at, locked_by) "
      + "VALUES (?, CURRENT_TIMESTAMP " + untilOffset + ", CURRENT_TIMESTAMP, ?) "
      + "ON CONFLICT (name) DO UPDATE SET lock_until = EXCLUDED.lock_until, locked_by = EXCLUDED.locked_by", name, lockedBy);
  }

  @Test
  @DisplayName("다른 파드가 잠금을 가지고 있으면 다시 정리를 건너뛴다")
  void retryPending_SkipsWhileAnotherPodHoldsLock() {
    holdLockOnOtherPod();

    cleaner.retryPending();

    verify(userDeletionRepository, never()).findByEventPublishedAtIsNullOrKeycloakDeletedAtIsNull();
    verify(userDeletionRepository, never()).deleteByEventPublishedAtIsNotNullAndKeycloakDeletedAtBefore(any());
  }

  @Test
  @DisplayName("잠금이 없으면 다시 정리가 돌고 잠금 행을 남긴다")
  void retryPending_RunsAndRecordsLock() {
    cleaner.retryPending();

    verify(userDeletionRepository).findByEventPublishedAtIsNullOrKeycloakDeletedAtIsNull();
    assertThat(jdbc.queryForObject("SELECT locked_by FROM shedlock WHERE name = ?", String.class,
      UserDeletionCleaner.LOCK_NAME)).isNotEqualTo("expired");
  }

  @Test
  @DisplayName("다른 파드가 같은 사용자를 정리 중이면 탈퇴 직후 정리를 넘기고 다음 다시 정리에 맡긴다")
  void cleanUp_SkipsWhileAnotherPodHoldsUserLock() {
    holdUserLockOnOtherPod("kc-1");

    cleaner.cleanUp("kc-1");

    verify(userDeletionRepository, never()).findById(anyString());
  }

  @Test
  @DisplayName("다시 정리가 끝나고 잠금을 잠시 쥐고 있어도 방금 탈퇴한 사용자는 바로 정리한다")
  void cleanUp_RunsRightAfterRetry() {
    cleaner.retryPending();

    cleaner.cleanUp("kc-1");

    verify(userDeletionRepository).findById("kc-1");
  }

  @Test
  @DisplayName("다른 파드가 다시 정리를 돌려도 방금 탈퇴한 사용자는 바로 정리한다")
  void cleanUp_RunsWhileAnotherPodRetries() {
    holdLockOnOtherPod();

    cleaner.cleanUp("kc-1");

    verify(userDeletionRepository).findById("kc-1");
  }

  @Test
  @DisplayName("다시 정리는 다른 파드가 바로 정리 중인 사용자를 건너뛰고 끝난 기록 지우기는 한다")
  void retryPending_SkipsUserBeingCleanedUp() {
    given(userDeletionRepository.findByEventPublishedAtIsNullOrKeycloakDeletedAtIsNull())
      .willReturn(List.of(UserDeletion.of("kc-1", LocalDateTime.now())));
    holdUserLockOnOtherPod("kc-1");

    cleaner.retryPending();

    verify(keycloakService, never()).deleteUser(anyString());
    verify(userDeletionRepository).deleteByEventPublishedAtIsNotNullAndKeycloakDeletedAtBefore(any());
  }

  @Test
  @DisplayName("탈퇴 직후 정리가 끝나면 잠금을 풀어 다음 다시 정리가 바로 돈다")
  void cleanUp_ReleasesLockAfterward() {
    cleaner.cleanUp("kc-1");

    verify(userDeletionRepository).findById("kc-1");
    cleaner.retryPending();
    verify(userDeletionRepository).findByEventPublishedAtIsNullOrKeycloakDeletedAtIsNull();
  }
}
