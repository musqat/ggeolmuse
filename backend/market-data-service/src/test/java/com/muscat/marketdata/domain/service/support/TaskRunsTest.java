package com.muscat.marketdata.domain.service.support;

import static org.assertj.core.api.Assertions.assertThat;

import com.muscat.marketdata.support.ScratchPostgres;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Instant;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabase;

// V19 로 만든 Postgres 표에 쓰고 읽음
@DisplayName("스케줄 작업 마지막 성공 시각")
class TaskRunsTest {

  private final EmbeddedDatabase db = ScratchPostgres.create("db/migration/V19__Create_Task_Success.sql");
  private final JdbcTemplate jdbc = new JdbcTemplate(db);
  private final SimpleMeterRegistry registry = new SimpleMeterRegistry();
  private final TaskRuns runs = new TaskRuns(registry, jdbc);

  @AfterEach
  void tearDown() {
    db.shutdown();
  }

  private static double lastSuccess(SimpleMeterRegistry registry, String task) {
    return registry.get("marketdata.task.last.success").tag("task", task).gauge().value();
  }

  private Long stored(String task) {
    return jdbc.query("SELECT succeeded_at FROM task_success WHERE task = ?",
      rs -> rs.next() ? rs.getLong(1) : null, task);
  }

  @Test
  @DisplayName("캔들 · 환율 · 시가총액은 뜰 때 0 으로 올리고, 신규 상장은 지켜보기 전까지 지표가 없다")
  void watchesAlwaysRunningTasks() {
    assertThat(lastSuccess(registry, TaskRuns.CANDLES)).isZero();
    assertThat(lastSuccess(registry, TaskRuns.FX)).isZero();
    assertThat(lastSuccess(registry, TaskRuns.MARKET_CAP)).isZero();
    assertThat(registry.find("marketdata.task.last.success").tag("task", TaskRuns.NEW_LISTING).gauge()).isNull();

    runs.watch(TaskRuns.NEW_LISTING);
    runs.watch(TaskRuns.NEW_LISTING);

    assertThat(registry.find("marketdata.task.last.success").tag("task", TaskRuns.NEW_LISTING).gauges()).hasSize(1);
    assertThat(lastSuccess(registry, TaskRuns.NEW_LISTING)).isZero();
  }

  @Test
  @DisplayName("성공하면 그 작업만 지금 시각으로 바꾸고 표에도 남긴다")
  void succeededSetsNowAndStores() {
    long before = System.currentTimeMillis() / 1000;

    runs.succeeded(TaskRuns.FX);
    runs.succeeded(TaskRuns.FX);

    assertThat(lastSuccess(registry, TaskRuns.FX)).isGreaterThanOrEqualTo(before);
    assertThat(lastSuccess(registry, TaskRuns.MARKET_CAP)).isZero();
    assertThat(stored(TaskRuns.FX)).isEqualTo((long) lastSuccess(registry, TaskRuns.FX));
    assertThat(stored(TaskRuns.MARKET_CAP)).isNull();
  }

  @Test
  @DisplayName("다시 뜬 파드는 표에 남은 성공 시각을 읽어 이어 낸다(지켜보지 않던 작업도)")
  void restartedPodLoadsStoredSuccess() {
    runs.succeeded(TaskRuns.FX);
    runs.succeeded(TaskRuns.NEW_LISTING);
    long fx = stored(TaskRuns.FX);
    long newListing = stored(TaskRuns.NEW_LISTING);

    SimpleMeterRegistry restarted = new SimpleMeterRegistry();
    TaskRuns again = new TaskRuns(restarted, jdbc);
    again.load();

    assertThat(lastSuccess(restarted, TaskRuns.FX)).isEqualTo(fx);
    assertThat(lastSuccess(restarted, TaskRuns.NEW_LISTING)).isEqualTo(newListing);
    assertThat(lastSuccess(restarted, TaskRuns.CANDLES)).isZero();
  }

  @Test
  @DisplayName("그 시각 뒤로 성공한 기록이 있는지 작업마다 따로 본다")
  void succeededSinceLooksAtTable() {
    Instant before = Instant.now().minusSeconds(5);
    runs.succeeded(TaskRuns.CANDLE_PUBLISH);

    assertThat(runs.succeededSince(TaskRuns.CANDLE_PUBLISH, before)).isTrue();
    assertThat(runs.succeededSince(TaskRuns.CANDLE_PUBLISH, Instant.now().plusSeconds(60))).isFalse();
    assertThat(runs.succeededSince(TaskRuns.CANDLES, before)).isFalse();
  }

  @Test
  @DisplayName("표를 읽고 쓰지 못해도 예외 없이 지표만 바꾼다")
  void missingTableKeepsGauge() {
    jdbc.execute("DROP TABLE task_success");
    long before = System.currentTimeMillis() / 1000;

    runs.load();
    runs.succeeded(TaskRuns.MARKET_CAP);

    assertThat(lastSuccess(registry, TaskRuns.MARKET_CAP)).isGreaterThanOrEqualTo(before);
    assertThat(runs.succeededSince(TaskRuns.CANDLES, Instant.EPOCH)).isTrue();
  }
}
