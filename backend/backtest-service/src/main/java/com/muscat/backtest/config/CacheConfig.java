package com.muscat.backtest.config;

import com.github.benmanes.caffeine.cache.Caffeine;
import java.util.concurrent.TimeUnit;
import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.cache.caffeine.CaffeineCacheManager;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
@EnableCaching
public class CacheConfig {

  public static final String LATEST_FX_RATE = "latestFxRate";

  // 최신 환율 한 값을 60초 동안
  @Bean
  public CacheManager cacheManager() {
    CaffeineCacheManager manager = new CaffeineCacheManager(LATEST_FX_RATE);
    manager.setCaffeine(Caffeine.newBuilder()
      .maximumSize(1)
      .expireAfterWrite(60, TimeUnit.SECONDS)
      .recordStats());
    return manager;
  }
}
