package com.muscat.trade.domain.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

// Flyway 마이그레이션을 끝까지 돌린 Postgres 스키마 확인
@Testcontainers
@DisplayName("Flyway 마이그레이션 (TestContainers)")
class FlywayMigrationIT {

  @Container
  static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:15-alpine");

  private static void migrate() {
    Flyway.configure()
      .dataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())
      .load()
      .migrate();
  }

  private static Connection connect() throws SQLException {
    return DriverManager.getConnection(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
  }

  @Test
  @DisplayName("종목 코드 칸은 주문이 받는 종목 코드 길이(16)까지 받는다")
  void migrate_SymbolColumnsFitSymbolPattern() throws Exception {
    migrate();

    try (Connection connection = connect();
         PreparedStatement statement = connection.prepareStatement(
           "SELECT table_name, character_maximum_length FROM information_schema.columns "
             + "WHERE table_schema = 'public' AND column_name = 'symbol' ORDER BY table_name");
         ResultSet columns = statement.executeQuery()) {
      java.util.Map<String, Integer> lengths = new java.util.TreeMap<>();
      while (columns.next()) {
        lengths.put(columns.getString("table_name"), columns.getInt("character_maximum_length"));
      }
      assertThat(lengths).containsOnly(
        Map.entry("dividend_payouts", 16), Map.entry("holdings", 16),
        Map.entry("stock_splits", 16), Map.entry("trades", 16));
    }
  }

  @Test
  @DisplayName("체결가와 평균 매수가 칸은 정수 13자리 · 소수 6자리, 수수료 칸은 체결 금액과 같은 자릿수")
  void migrate_PriceColumnsKeepSixDecimals() throws Exception {
    migrate();

    try (Connection connection = connect();
         PreparedStatement statement = connection.prepareStatement(
           "SELECT table_name || '.' || column_name, numeric_precision || ',' || numeric_scale "
             + "FROM information_schema.columns WHERE table_schema = 'public' "
             + "AND (table_name, column_name) IN (('trades', 'price'), ('trades', 'fee'), ('trades', 'total_amount'), ('holdings', 'avg_purchase_price'))");
         ResultSet columns = statement.executeQuery()) {
      Map<String, String> found = new HashMap<>();
      while (columns.next()) {
        found.put(columns.getString(1), columns.getString(2));
      }
      assertThat(found).containsOnly(Map.entry("trades.price", "19,6"),
        Map.entry("trades.fee", "15,2"), Map.entry("trades.total_amount", "15,2"),
        Map.entry("holdings.avg_purchase_price", "19,6"));
    }
  }

  @Test
  @DisplayName("체결 수량 · 가격 · 가격 유형 · 수수료 · 종류 · 상태와 보유 수량에 검사 제약이 있고 기존 행까지 확인을 마친다, 음수 보유는 DB 가 막는다")
  void migrate_AddsValidatedCheckConstraints() throws Exception {
    migrate();

    try (Connection connection = connect()) {
      java.util.Map<String, Boolean> checks = new java.util.TreeMap<>();
      try (PreparedStatement statement = connection.prepareStatement(
        "SELECT conname, convalidated FROM pg_constraint WHERE contype = 'c' AND conrelid IN ('trades'::regclass, 'holdings'::regclass)");
           ResultSet rows = statement.executeQuery()) {
        while (rows.next()) {
          checks.put(rows.getString("conname"), rows.getBoolean("convalidated"));
        }
      }
      assertThat(checks).containsOnly(
        Map.entry("ck_holdings_total_quantity_non_negative", true),
        Map.entry("ck_trades_fee_non_negative", true),
        Map.entry("ck_trades_price_non_negative", true),
        Map.entry("ck_trades_price_type", true),
        Map.entry("ck_trades_quantity_positive", true),
        Map.entry("ck_trades_status", true),
        Map.entry("ck_trades_trade_type", true));

      try (PreparedStatement insert = connection.prepareStatement(
        "INSERT INTO holdings (user_id, account_id, symbol, total_quantity, created_at, last_updated_at) "
          + "VALUES ('u', 1, 'AAPL', -1, now(), now())")) {
        assertThatThrownBy(insert::executeUpdate).isInstanceOf(SQLException.class)
          .extracting(e -> ((SQLException) e).getSQLState()).isEqualTo("23514");
      }
    }
  }

  @Test
  @DisplayName("배당 몫 테이블로 옮긴 옛 dividends 테이블을 지운다")
  void migrate_DropsOldDividendsTable() throws Exception {
    migrate();

    try (Connection connection = connect();
         ResultSet tables = connection.getMetaData().getTables(null, "public", "dividends", new String[]{"TABLE"})) {
      assertThat(tables.next()).isFalse();
    }
  }

  @Test
  @DisplayName("대기 매수 다시 보내기 · 지표 조회가 대기 행만 읽도록 부분 인덱스를 만든다")
  void migrate_AddsPendingBuyIndex() throws Exception {
    migrate();

    try (Connection connection = connect();
         PreparedStatement statement = connection.prepareStatement(
           "SELECT indexdef FROM pg_indexes WHERE tablename = 'trades' AND indexname = 'idx_trades_pending'");
         ResultSet index = statement.executeQuery()) {
      assertThat(index.next()).isTrue();
      assertThat(index.getString("indexdef")).contains("(event_published_at)").contains("'PENDING'");
    }
  }

  @Test
  @DisplayName("수익 흐름 테이블은 계좌 · 거래일마다 한 줄만 받는다")
  void migrate_AccountProfitDailyUniquePerAccountAndDate() throws Exception {
    migrate();

    try (Connection connection = connect();
         PreparedStatement statement = connection.prepareStatement(
           "SELECT indexdef FROM pg_indexes WHERE tablename = 'account_profit_daily' AND indexname = 'uk_account_profit_daily'");
         ResultSet index = statement.executeQuery()) {
      assertThat(index.next()).isTrue();
      assertThat(index.getString("indexdef")).contains("UNIQUE").contains("(account_id, trade_date)");
    }
  }

  @Test
  @DisplayName("계좌 삭제가 쓰는 계좌별 체결 인덱스를 두고 다른 인덱스와 겹치거나 앞 칸이 같은 인덱스는 지운다")
  void migrate_AccountTradeIndexWithoutDuplicates() throws Exception {
    migrate();

    try (Connection connection = connect();
         PreparedStatement statement = connection.prepareStatement(
           "SELECT indexname, indexdef FROM pg_indexes WHERE tablename IN ('trades', 'holdings')");
         ResultSet indexes = statement.executeQuery()) {
      java.util.Map<String, String> found = new java.util.HashMap<>();
      while (indexes.next()) {
        found.put(indexes.getString("indexname"), indexes.getString("indexdef"));
      }
      assertThat(found.get("idx_trades_account")).contains("(account_id)");
      assertThat(found).doesNotContainKeys("idx_trades_recent_user", "idx_trades_user_account",
        "idx_holdings_active_account", "idx_holdings_user_account", "idx_holdings_user_id");
    }
  }

  @Test
  @DisplayName("체결 · 보유에는 코드의 조회가 쓰는 인덱스만 있다")
  void migrate_KeepsOnlyQueriedIndexes() throws Exception {
    migrate();

    try (Connection connection = connect();
         PreparedStatement statement = connection.prepareStatement(
           "SELECT indexname FROM pg_indexes WHERE tablename IN ('trades', 'holdings')");
         ResultSet indexes = statement.executeQuery()) {
      List<String> found = new ArrayList<>();
      while (indexes.next()) {
        found.add(indexes.getString("indexname"));
      }
      assertThat(found).containsExactlyInAnyOrder("trades_pkey", "idx_trades_user_executed_at",
        "idx_trades_user_symbol_executed", "idx_trades_fifo_validation", "idx_trades_symbol_date", "idx_trades_account",
        "idx_trades_unpublished", "idx_trades_pending", "idx_trades_unsettled_sell",
        "holdings_pkey", "holdings_user_id_account_id_symbol_key", "idx_holdings_account_symbol");
    }
  }

  @Test
  @DisplayName("수익 흐름 테이블은 그 날짜 투자 원금을 달러 · 원화로 빈 값 없이 받는다")
  void migrate_AccountProfitDailyInvestedColumns() throws Exception {
    migrate();

    try (Connection connection = connect();
         PreparedStatement statement = connection.prepareStatement(
           "SELECT column_name, is_nullable FROM information_schema.columns "
             + "WHERE table_name = 'account_profit_daily' AND column_name LIKE 'invested%' ORDER BY column_name");
         ResultSet columns = statement.executeQuery()) {
      List<String> found = new ArrayList<>();
      while (columns.next()) {
        found.add(columns.getString("column_name") + ":" + columns.getString("is_nullable"));
      }
      assertThat(found).containsExactly("invested_krw:NO", "invested_usd:NO");
    }
  }
}
