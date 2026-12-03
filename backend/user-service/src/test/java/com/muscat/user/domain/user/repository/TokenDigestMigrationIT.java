package com.muscat.user.domain.user.repository;

import static org.assertj.core.api.Assertions.assertThat;

import com.muscat.commonlib.util.Hashes;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

// V14 까지의 인증 · 재설정 토큰 원문에 V15 를 돌린 Postgres 값 확인
@Testcontainers
@DisplayName("토큰 원문을 SHA-256 으로 바꾸는 마이그레이션 (TestContainers)")
class TokenDigestMigrationIT {

  @Container
  static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:15-alpine");

  private static final LocalDateTime DAY = LocalDateTime.of(2026, 12, 1, 10, 0);

  @BeforeEach
  void emptySchema() throws SQLException {
    try (Connection connection = connect(); Statement statement = connection.createStatement()) {
      statement.execute("DROP SCHEMA public CASCADE");
      statement.execute("CREATE SCHEMA public");
    }
    Flyway.configure()
      .dataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())
      .target("14")
      .load()
      .migrate();
  }

  private static Connection connect() throws SQLException {
    return DriverManager.getConnection(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
  }

  @Test
  @DisplayName("이미 보낸 메일의 토큰 원문이 V15 뒤에도 SHA-256 으로 찾아진다")
  void migrate_StoresDigestOfIssuedTokens() throws SQLException {
    try (Connection connection = connect()) {
      long user = insertUser(connection);
      insert(connection, "INSERT INTO email_verification_tokens (token, user_id, created_at, expiry_date) VALUES (?, ?, ?, ?)",
        "mailed-verify-token", user);
      insert(connection, "INSERT INTO password_reset_tokens (token, user_id, created_at, expiry_date) VALUES (?, ?, ?, ?)",
        "mailed-reset-token", user);
    }

    Flyway.configure()
      .dataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())
      .load()
      .migrate();

    try (Connection connection = connect()) {
      assertThat(token(connection, "email_verification_tokens")).isEqualTo(Hashes.sha256Hex("mailed-verify-token"));
      assertThat(token(connection, "password_reset_tokens")).isEqualTo(Hashes.sha256Hex("mailed-reset-token"));
    }
  }

  private static long insertUser(Connection connection) throws SQLException {
    try (PreparedStatement statement = connection.prepareStatement(
      "INSERT INTO users (email, nickname, keycloak_id, created_at, updated_at) VALUES (?, ?, ?, ?, ?) RETURNING id")) {
      statement.setString(1, "token@example.com");
      statement.setString(2, "토큰");
      statement.setString(3, "keycloak-token");
      statement.setTimestamp(4, Timestamp.valueOf(DAY));
      statement.setTimestamp(5, Timestamp.valueOf(DAY));
      try (ResultSet rs = statement.executeQuery()) {
        rs.next();
        return rs.getLong(1);
      }
    }
  }

  private static void insert(Connection connection, String sql, String token, long user) throws SQLException {
    try (PreparedStatement statement = connection.prepareStatement(sql)) {
      statement.setString(1, token);
      statement.setLong(2, user);
      statement.setTimestamp(3, Timestamp.valueOf(DAY));
      statement.setTimestamp(4, Timestamp.valueOf(DAY.plusHours(24)));
      statement.executeUpdate();
    }
  }

  private static String token(Connection connection, String table) throws SQLException {
    try (Statement statement = connection.createStatement();
         ResultSet rs = statement.executeQuery("SELECT token FROM " + table)) {
      rs.next();
      return rs.getString(1);
    }
  }
}
