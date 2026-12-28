package com.muscat.marketdata.domain.service.support;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

// 스케줄 작업마다 마지막으로 성공한 시각을 task_success 테이블에 남기고 지표로 내는 기록(다시 뜬 파드는 테이블 값을 읽어 이어 냄)
@Slf4j
@Component
public class TaskRuns {

  public static final String CANDLES = "candles";
  // 아침 일봉 갱신 이벤트를 모두 발행함
  public static final String CANDLE_PUBLISH = "candle_publish";
  public static final String FX = "fx";
  public static final String MARKET_CAP = "market_cap";
  public static final String NEW_LISTING = "new_listing";

  private final MeterRegistry registry;
  private final JdbcTemplate jdbc;
  private final Map<String, AtomicLong> lastSuccess = new ConcurrentHashMap<>();

  public TaskRuns(MeterRegistry registry, JdbcTemplate jdbc) {
    this.registry = registry;
    this.jdbc = jdbc;
    watch(CANDLES);
    watch(FX);
    watch(MARKET_CAP);
  }

  // 지표에 작업을 올림(켜진 작업만, 여러 번 불러도 하나)
  public void watch(String task) {
    lastSuccess.computeIfAbsent(task, name -> {
      AtomicLong seconds = new AtomicLong();
      Gauge.builder("marketdata.task.last.success", seconds, AtomicLong::get)
        .tag("task", name)
        .baseUnit("seconds")
        .description("스케줄 작업이 마지막으로 성공한 시각(epoch 초)")
        .register(registry);
      return seconds;
    });
  }

  // 테이블에 남은 성공 시각으로 지표를 채움
  @EventListener(ApplicationReadyEvent.class)
  public void load() {
    try {
      jdbc.query("SELECT task, succeeded_at FROM task_success", rs -> {
        String task = rs.getString(1);
        watch(task);
        lastSuccess.get(task).accumulateAndGet(rs.getLong(2), Math::max);
      });
    } catch (DataAccessException e) {
      log.warn("작업 성공 시각을 읽지 못함: {}", e.getMessage());
    }
  }

  // since 뒤로 성공한 기록이 테이블에 있는지(읽지 못하면 있는 것으로 봄)
  public boolean succeededSince(String task, Instant since) {
    try {
      Integer rows = jdbc.queryForObject("SELECT COUNT(*) FROM task_success WHERE task = ? AND succeeded_at >= ?",
        Integer.class, task, since.getEpochSecond());
      return rows == null || rows > 0;
    } catch (DataAccessException e) {
      log.warn("작업 성공 시각을 읽지 못함: task={}, error={}", task, e.getMessage());
      return true;
    }
  }

  public void succeeded(String task) {
    long seconds = System.currentTimeMillis() / 1000;
    watch(task);
    lastSuccess.get(task).set(seconds);
    try {
      if (jdbc.update("UPDATE task_success SET succeeded_at = ? WHERE task = ?", seconds, task) == 0) {
        jdbc.update("INSERT INTO task_success (task, succeeded_at) VALUES (?, ?)", task, seconds);
      }
    } catch (DataAccessException e) {
      // 두 파드가 같은 때 넣은 경우 포함
      log.warn("작업 성공 시각을 남기지 못함: task={}, error={}", task, e.getMessage());
    }
  }
}
