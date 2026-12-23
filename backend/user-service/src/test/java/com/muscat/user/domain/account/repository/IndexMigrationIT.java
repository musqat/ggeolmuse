package com.muscat.user.domain.account.repository;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

// 마이그레이션을 끝까지 돌린 Postgres 의 인덱스 목록
@Testcontainers
@DisplayName("사용자 · 계좌 인덱스 마이그레이션 (TestContainers)")
class IndexMigrationIT {

  @Container
  static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:15-alpine");

  @Test
  @DisplayName("사용자 · 계좌 · 거래 내역 · 토큰 테이블에는 조회와 유일 제약이 쓰는 인덱스만 남긴다")
  void migrate_KeepsOnlyQueriedIndexes() throws SQLException {
    Flyway.configure()
      .dataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())
      .load()
      .migrate();

    assertThat(indexNames()).containsExactlyInAnyOrder(
      "users_pkey", "users_email_key", "uk_users_keycloak_id", "uk_users_nickname", "idx_users_email_verified",
      "account_pkey", "account_account_number_key", "ux_account_user_name",
      "account_history_pkey", "ux_acct_hist_reference", "ux_acct_hist_source", "idx_acct_hist_type_time",
      "email_verification_tokens_pkey", "email_verification_tokens_token_key", "idx_email_token_user",
      "password_reset_tokens_pkey", "password_reset_tokens_token_key", "idx_password_reset_user_id");
  }

  private static List<String> indexNames() throws SQLException {
    List<String> names = new ArrayList<>();
    try (Connection connection = DriverManager.getConnection(postgres.getJdbcUrl(), postgres.getUsername(),
      postgres.getPassword());
         Statement statement = connection.createStatement();
         ResultSet rows = statement.executeQuery("SELECT indexname FROM pg_indexes WHERE schemaname = 'public'"
           + " AND tablename IN ('users', 'account', 'account_history', 'email_verification_tokens', 'password_reset_tokens')")) {
      while (rows.next()) {
        names.add(rows.getString(1));
      }
    }
    return names;
  }
}
