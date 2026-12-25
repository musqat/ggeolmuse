package com.muscat.marketdata.domain.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.reset;

import com.muscat.marketdata.domain.entity.Asset;
import com.muscat.marketdata.domain.model.CandleSave;
import com.muscat.marketdata.domain.port.AssetEventPort;
import com.muscat.marketdata.domain.repository.AssetRepository;
import com.muscat.marketdata.domain.service.AssetService;
import com.muscat.marketdata.domain.service.CandleUpdateService;
import java.time.Clock;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.cache.concurrent.ConcurrentMapCacheManager;
import org.springframework.context.annotation.Bean;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

// 캐시 비우기는 캐시 프록시에서만 동작해 스프링 컨텍스트로 확인
@SpringJUnitConfig(AssetServiceCacheTest.Config.class)
@DisplayName("종목 관리 - 상장 여부나 최신 종가를 바꾸면 배당수익률 정렬 순서 캐시를 비운다")
class AssetServiceCacheTest {

  private static final String SYMBOL = "AAPL";
  private static final String KEY = "ALL:false:2026-01-09";

  // @Configuration 을 빼야 앱의 @ComponentScan 에 안 잡힘(cacheManager 충돌)
  @EnableCaching
  static class Config {

    @Bean
    CacheManager cacheManager() {
      return new ConcurrentMapCacheManager("dividendYieldOrder");
    }

    @Bean
    AssetRepository assetRepository() {
      return mock(AssetRepository.class);
    }

    @Bean
    CandleUpdateService candleUpdateService() {
      return mock(CandleUpdateService.class);
    }

    @Bean
    AssetService assetService(AssetRepository assetRepository, CandleUpdateService candleUpdateService) {
      return new AssetServiceImpl(assetRepository, candleUpdateService, mock(AssetEventPort.class), new TransactionTemplate(mock(PlatformTransactionManager.class)), Clock.systemDefaultZone());
    }
  }

  @Autowired
  private AssetService assetService;

  @Autowired
  private AssetRepository assetRepository;

  @Autowired
  private CandleUpdateService candleUpdateService;

  @Autowired
  private CacheManager cacheManager;

  @BeforeEach
  void fillCache() {
    reset(assetRepository, candleUpdateService);
    cacheManager.getCache("dividendYieldOrder").put(KEY, List.of(SYMBOL));
    given(assetRepository.findById(SYMBOL)).willReturn(Optional.of(Asset.builder().symbol(SYMBOL).active(true).build()));
  }

  private boolean cached() {
    return cacheManager.getCache("dividendYieldOrder").get(KEY) != null;
  }

  @Test
  @DisplayName("종목을 지우면 비운다")
  void deleteEvicts() {
    assetService.deleteAsset(SYMBOL);

    assertThat(cached()).isFalse();
  }

  @Test
  @DisplayName("지운 종목을 되살리면 비운다")
  void restoreEvicts() {
    assetService.restoreAsset(SYMBOL);

    assertThat(cached()).isFalse();
  }

  @Test
  @DisplayName("여러 종목을 한 번에 지우면 비운다")
  void deleteManyEvicts() {
    given(assetRepository.findAllById(List.of(SYMBOL))).willReturn(List.of(Asset.builder().symbol(SYMBOL).active(true).build()));

    assetService.deleteAssets(List.of(SYMBOL));

    assertThat(cached()).isFalse();
  }

  @Test
  @DisplayName("여러 종목을 한 번에 되살리면 비운다")
  void restoreManyEvicts() {
    given(assetRepository.findAllById(List.of(SYMBOL))).willReturn(List.of(Asset.builder().symbol(SYMBOL).active(false).build()));

    assetService.restoreAssets(List.of(SYMBOL));

    assertThat(cached()).isFalse();
  }

  @Test
  @DisplayName("한 종목 가격을 다시 받으면 비운다")
  void updatePriceEvicts() {
    given(assetRepository.existsById(SYMBOL)).willReturn(true);
    given(candleUpdateService.saveCandles(eq(SYMBOL), any(), any())).willReturn(CandleSave.saved(1));

    assetService.updateAssetPrice(SYMBOL);

    assertThat(cached()).isFalse();
  }
}
