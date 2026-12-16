package com.muscat.user.domain.account.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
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

// V17 까지의 계좌 내역에 V18 을 돌린 Postgres 값 확인
@Testcontainers
@DisplayName("계좌 원장 칸 마이그레이션 (TestContainers)")
class AccountLedgerMigrationIT {

  @Container
  static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:15-alpine");

  private static final LocalDateTime DAY = LocalDateTime.of(2026, 11, 2, 10, 0);

  @BeforeEach
  void emptySchema() throws SQLException {
    try (Connection connection = connect(); Statement statement = connection.createStatement()) {
      statement.execute("DROP SCHEMA public CASCADE");
      statement.execute("CREATE SCHEMA public");
    }
    Flyway.configure()
      .dataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())
      .target("17")
      .load()
      .migrate();
  }

  private static void migrateToLatest() {
    Flyway.configure()
      .dataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())
      .load()
      .migrate();
  }

  private static Connection connect() throws SQLException {
    return DriverManager.getConnection(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
  }

  @Test
  @DisplayName("옛 내역은 종류로 부호를 되살리고, 시작 잔액은 지금 잔액 − 옛 변화 합이라 대조가 맞는다")
  void backfillKeepsBalanceEqualToLedger() throws SQLException {
    long account;
    try (Connection connection = connect()) {
      // 초기 원화 1,000,000 + 입금 500,000 − 환전 1,300,000 = 200,000원, 환전 1,000 − 매수 900 + 매도 300 + 배당 12 − 반환 2 = 410달러
      account = insertAccount(connection, insertUser(connection), "200000", "410.00");
      history(connection, account, "DEPOSIT", "500000", "KRW", null, null, null);
      history(connection, account, "EXCHANGE", "1000.00", "USD", "KRW", "USD", "1300000");
      history(connection, account, "TRADE_BUY", "900.00", "USD", null, null, null);
      history(connection, account, "TRADE_SELL", "300.00", "USD", null, null, null);
      history(connection, account, "DIVIDEND", "12.00", "USD", null, null, null);
      history(connection, account, "DIVIDEND_REVERSAL", "2.00", "USD", null, null, null);
    }

    migrateToLatest();

    try (Connection connection = connect(); Statement statement = connection.createStatement()) {
      try (ResultSet sums = statement.executeQuery(
        "SELECT SUM(delta_krw), SUM(delta_usd) FROM account_history WHERE account_id = " + account)) {
        sums.next();
        assertThat(sums.getBigDecimal(1)).isEqualByComparingTo("-800000");
        assertThat(sums.getBigDecimal(2)).isEqualByComparingTo("410.00");
      }
      try (ResultSet opening = statement.executeQuery(
        "SELECT ledger_opening_krw, ledger_opening_usd FROM account WHERE id = " + account)) {
        opening.next();
        assertThat(opening.getBigDecimal(1)).isEqualByComparingTo("1000000");
        assertThat(opening.getBigDecimal(2)).isEqualByComparingTo("0");
      }
    }
  }

  @Test
  @DisplayName("같은 출처 종류 · 번호를 두 번 쓰면 제약 위반, 출처 번호가 없는 행은 여럿 둘 수 있다")
  void sourceIsUnique() throws SQLException {
    migrateToLatest();
    try (Connection connection = connect()) {
      long account = insertAccount(connection, insertUser(connection), "0", "0");
      ledger(connection, account, "TRADE", "41");
      ledger(connection, account, "DIVIDEND", null);
      ledger(connection, account, "DIVIDEND", null);

      assertThatThrownBy(() -> ledger(connection, account, "TRADE", "41")).isInstanceOf(SQLException.class)
        .hasMessageContaining("ux_acct_hist_source");
    }
  }

  private static long insertUser(Connection connection) throws SQLException {
    try (PreparedStatement statement = connection.prepareStatement(
      "INSERT INTO users (email, nickname, keycloak_id, created_at, updated_at) VALUES (?, ?, ?, ?, ?) RETURNING id")) {
      statement.setString(1, "ledger@example.com");
      statement.setString(2, "원장");
      statement.setString(3, "keycloak-ledger");
      statement.setTimestamp(4, Timestamp.valueOf(DAY));
      statement.setTimestamp(5, Timestamp.valueOf(DAY));
      return returnedId(statement);
    }
  }

  private static long insertAccount(Connection connection, long userId, String krw, String usd) throws SQLException {
    try (PreparedStatement statement = connection.prepareStatement(
      "INSERT INTO account (user_id, account_number, account_name, balance_krw, balance_usd, created_at, updated_at) "
        + "VALUES (?, ?, ?, ?, ?, ?, ?) RETURNING id")) {
      statement.setLong(1, userId);
      statement.setString(2, "ACC-LEDGER");
      statement.setString(3, "원장 계좌");
      statement.setBigDecimal(4, new BigDecimal(krw));
      statement.setBigDecimal(5, new BigDecimal(usd));
      statement.setTimestamp(6, Timestamp.valueOf(DAY));
      statement.setTimestamp(7, Timestamp.valueOf(DAY));
      return returnedId(statement);
    }
  }

  // 옛 모양 내역(amount 는 절댓값, 환전은 받은 금액 · 낸 금액)
  private static void history(Connection connection, long accountId, String type, String amount, String currency,
                              String from, String to, String original) throws SQLException {
    try (PreparedStatement statement = connection.prepareStatement(
      "INSERT INTO account_history (account_id, transaction_type, amount, currency, created_at, from_currency, "
        + "to_currency, original_amount) VALUES (?, ?, ?, ?, ?, ?, ?, ?)")) {
      statement.setLong(1, accountId);
      statement.setString(2, type);
      statement.setBigDecimal(3, new BigDecimal(amount));
      statement.setString(4, currency);
      statement.setTimestamp(5, Timestamp.valueOf(DAY));
      statement.setString(6, from);
      statement.setString(7, to);
      statement.setBigDecimal(8, original == null ? null : new BigDecimal(original));
      statement.executeUpdate();
    }
  }

  private static void ledger(Connection connection, long accountId, String sourceType, String sourceId)
    throws SQLException {
    try (PreparedStatement statement = connection.prepareStatement(
      "INSERT INTO account_history (account_id, transaction_type, amount, currency, created_at, source_type, source_id) "
        + "VALUES (?, 'TRADE_BUY', 1, 'USD', ?, ?, ?)")) {
      statement.setLong(1, accountId);
      statement.setTimestamp(2, Timestamp.valueOf(DAY));
      statement.setString(3, sourceType);
      statement.setString(4, sourceId);
      statement.executeUpdate();
    }
  }

  private static long returnedId(PreparedStatement statement) throws SQLException {
    try (ResultSet keys = statement.executeQuery()) {
      keys.next();
      return keys.getLong(1);
    }
  }
}
