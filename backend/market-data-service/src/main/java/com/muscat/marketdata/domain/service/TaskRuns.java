package com.muscat.marketdata.domain.service;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import org.springframework.stereotype.Component;

// 스케줄 작업마다 마지막으로 성공한 시각을 지표로 내는 기록
@Component
public class TaskRuns {

  public static final String FX = "fx";
  public static final String MARKET_CAP = "market_cap";
  public static final String NEW_LISTING = "new_listing";

  private final MeterRegistry registry;
  private final Map<String, AtomicLong> lastSuccess = new ConcurrentHashMap<>();

  public TaskRuns(MeterRegistry registry) {
    this.registry = registry;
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

  public void succeeded(String task) {
    watch(task);
    lastSuccess.get(task).set(System.currentTimeMillis() / 1000);
  }
}
