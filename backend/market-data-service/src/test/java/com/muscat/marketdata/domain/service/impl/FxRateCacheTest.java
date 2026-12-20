package com.muscat.marketdata.domain.service.impl;

import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import com.muscat.marketdata.domain.entity.FxRate;
import com.muscat.marketdata.domain.repository.FxRateRepository;
import com.muscat.marketdata.domain.service.FxRateService;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.cache.concurrent.ConcurrentMapCacheManager;
import org.springframework.context.annotation.Bean;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;

// 저장소의 저장 메서드에 단 캐시 비우기는 캐시 프록시에서만 동작해 스프링 컨텍스트로 확인
@SpringJUnitConfig(FxRateCacheTest.Config.class)
@DisplayName("최신 환율 캐시 - 환율을 저장하면 비운다")
class FxRateCacheTest {

  // @Configuration 을 빼야 앱의 @ComponentScan 에 안 잡힘(cacheManager 충돌)
  @EnableCaching
  static class Config {

    @Bean
    CacheManager cacheManager() {
      return new ConcurrentMapCacheManager("latestFxRate");
    }

    @Bean
    FxRateRepository fxRateRepository() {
      return mock(FxRateRepository.class);
    }

    @Bean
    FxRateService fxRateService(FxRateRepository fxRateRepository) {
      return new FxRateServiceImpl(fxRateRepository);
    }
  }

  @Autowired
  private FxRateService fxRateService;

  @Autowired
  private FxRateRepository fxRateRepository;

  private static FxRate rate(String value) {
    return FxRate.builder().date(LocalDate.of(2026, 12, 18)).rate(new BigDecimal(value)).currencyPair("USD/KRW").build();
  }

  @Test
  @DisplayName("한 건 저장 · 여러 건 저장 모두 다음 최신 환율 조회가 저장소를 다시 읽는다")
  void saveEvictsLatest() {
    given(fxRateRepository.findLatestRate()).willReturn(Optional.of(rate("1380")));

    fxRateService.getLatestRate();
    fxRateService.getLatestRate();
    fxRateRepository.save(rate("1390"));
    fxRateService.getLatestRate();
    fxRateRepository.saveAll(List.of(rate("1400")));
    fxRateService.getLatestRate();

    verify(fxRateRepository, times(3)).findLatestRate();
  }
}
