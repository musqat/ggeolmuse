package com.muscat.backtest.config;

import java.time.Clock;
import java.time.ZoneId;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

// 오늘 날짜를 정하는 시계(미국 장 기준 뉴욕 날짜)
@Configuration
public class ClockConfig {

  @Bean
  public Clock clock() {
    return Clock.system(ZoneId.of("America/New_York"));
  }
}
