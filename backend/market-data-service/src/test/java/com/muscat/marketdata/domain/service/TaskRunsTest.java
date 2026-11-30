package com.muscat.marketdata.domain.service;

import static org.assertj.core.api.Assertions.assertThat;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("스케줄 작업 마지막 성공 시각")
class TaskRunsTest {

  private final SimpleMeterRegistry registry = new SimpleMeterRegistry();
  private final TaskRuns runs = new TaskRuns(registry);

  private double lastSuccess(String task) {
    return registry.get("marketdata.task.last.success").tag("task", task).gauge().value();
  }

  @Test
  @DisplayName("환율 · 시가총액은 뜰 때 0 으로 올리고, 신규 상장은 지켜보기 전까지 지표가 없다")
  void watchesAlwaysRunningTasks() {
    assertThat(lastSuccess(TaskRuns.FX)).isZero();
    assertThat(lastSuccess(TaskRuns.MARKET_CAP)).isZero();
    assertThat(registry.find("marketdata.task.last.success").tag("task", TaskRuns.NEW_LISTING).gauge()).isNull();

    runs.watch(TaskRuns.NEW_LISTING);
    runs.watch(TaskRuns.NEW_LISTING);

    assertThat(registry.find("marketdata.task.last.success").tag("task", TaskRuns.NEW_LISTING).gauges()).hasSize(1);
    assertThat(lastSuccess(TaskRuns.NEW_LISTING)).isZero();
  }

  @Test
  @DisplayName("성공하면 그 작업만 지금 시각으로 바꾼다")
  void succeededSetsNow() {
    long before = System.currentTimeMillis() / 1000;

    runs.succeeded(TaskRuns.FX);

    assertThat(lastSuccess(TaskRuns.FX)).isGreaterThanOrEqualTo(before);
    assertThat(lastSuccess(TaskRuns.MARKET_CAP)).isZero();
  }
}
