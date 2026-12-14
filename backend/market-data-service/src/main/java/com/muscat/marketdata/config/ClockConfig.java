package com.muscat.marketdata.config;

import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

// 오늘 날짜 · 계산 시각용 시계(시스템 기본 시간대, 장 · 환율 날짜는 호출하는 쪽이 시간대를 정함)
@Configuration
public class ClockConfig {

  @Bean
  public Clock clock() {
    return Clock.systemDefaultZone();
  }
}
