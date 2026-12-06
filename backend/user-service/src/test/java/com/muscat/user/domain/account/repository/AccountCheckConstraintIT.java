package com.muscat.user.domain.account.repository;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Map;
import java.util.TreeMap;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

// 계좌 값 범위 검사 제약을 마이그레이션 끝까지 돌린 Postgres 에서 확인
@Testcontainers
@DisplayName("계좌 검사 제약 (TestContainers)")
class AccountCheckConstraintIT {

  @Container
  static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:15-alpine");

  @Test
  @DisplayName("원화 잔액 · 수수료율 · 슬리피지율에 검사 제약이 있고 기존 행까지 확인을 마친다(달러 잔액은 배당 반환으로 음수가 될 수 있어 없음)")
  void migrate_AddsValidatedAccountChecks() throws SQLException {
    Flyway.configure()
      .dataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())
      .load()
      .migrate();

    Map<String, Boolean> checks = new TreeMap<>();
    try (Connection connection = DriverManager.getConnection(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
         PreparedStatement statement = connection.prepareStatement(
           "SELECT conname, convalidated FROM pg_constraint WHERE contype = 'c' AND conrelid = 'account'::regclass");
         ResultSet rows = statement.executeQuery()) {
      while (rows.next()) {
        checks.put(rows.getString("conname"), rows.getBoolean("convalidated"));
      }
    }
    assertThat(checks).containsOnly(
      Map.entry("ck_account_balance_krw_non_negative", true),
      Map.entry("ck_account_commission_rate", true),
      Map.entry("ck_account_slippage_rate", true));
  }
}
