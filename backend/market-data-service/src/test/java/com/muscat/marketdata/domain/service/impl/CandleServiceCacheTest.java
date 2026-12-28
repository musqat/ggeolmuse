package com.muscat.marketdata.domain.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import com.muscat.marketdata.config.MarketDataProperties;
import com.muscat.marketdata.domain.entity.Candle;
import com.muscat.marketdata.domain.model.DividendYieldRule;
import com.muscat.marketdata.domain.model.ListedClose;
import com.muscat.marketdata.domain.repository.AssetRepository;
import com.muscat.marketdata.domain.repository.CandleRepository;
import com.muscat.marketdata.domain.repository.DividendRepository;
import com.muscat.marketdata.domain.service.CandleService;
import com.muscat.marketdata.domain.service.support.CurrentPriceReader;
import com.muscat.marketdata.domain.service.support.DividendYieldOrder;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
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

// unless · 비우기는 캐시 프록시에서만 동작해 스프링 컨텍스트로 확인
@SpringJUnitConfig(CandleServiceCacheTest.Config.class)
@DisplayName("시세 캐시 - 시세 없는 응답은 남기지 않고, 비우면 다시 읽는다")
class CandleServiceCacheTest {

  private static final String SYMBOL = "AAPL";
  private static final LocalDate DATE = LocalDate.of(2026, 1, 9);

  // @Configuration 을 빼야 앱의 @ComponentScan 에 안 잡힘(cacheManager 충돌)
  @EnableCaching
  static class Config {

    @Bean
    CacheManager cacheManager() {
      return new ConcurrentMapCacheManager("ohlc", "currentPrice", "dividendYieldOrder");
    }

    @Bean
    CandleRepository candleRepository() {
      return mock(CandleRepository.class);
    }

    @Bean
    AssetRepository assetRepository() {
      return mock(AssetRepository.class);
    }

    @Bean
    DividendYieldOrder dividendYieldOrder(AssetRepository assetRepository) {
      return new DividendYieldOrder(assetRepository, mock(DividendRepository.class));
    }

    @Bean
    CurrentPriceReader currentPriceReader(CandleRepository candleRepository, AssetRepository assetRepository) {
      return new CurrentPriceReader(candleRepository, assetRepository, new MarketDataProperties());
    }

    @Bean
    CandleService candleService(CandleRepository candleRepository, AssetRepository assetRepository,
                                DividendYieldOrder dividendYieldOrder, CacheManager cacheManager,
                                CurrentPriceReader currentPriceReader) {
      return new CandleServiceImpl(candleRepository, assetRepository, mock(DividendRepository.class),
        new MarketDataProperties(), dividendYieldOrder, cacheManager, currentPriceReader, Clock.systemDefaultZone());
    }
  }

  @Autowired
  private CandleService candleService;

  @Autowired
  private CandleRepository candleRepository;

  @Autowired
  private AssetRepository assetRepository;

  @Autowired
  private DividendYieldOrder dividendYieldOrder;

  @Autowired
  private CacheManager cacheManager;

  @BeforeEach
  void clear() {
    cacheManager.getCacheNames().forEach(name -> cacheManager.getCache(name).clear());
    reset(candleRepository, assetRepository);
  }

  private static Candle candle() {
    BigDecimal price = new BigDecimal("150.00");
    return Candle.builder().symbol(SYMBOL).date(DATE)
      .open(price).high(price).low(price).close(price).adjustedClose(price)
      .volume(1000L).currency("USD").build();
  }

  @Test
  @DisplayName("OHLC: 시세 없음은 캐시하지 않아 데이터가 들어오면 바로 보이고, 시세 있음은 캐시한다")
  void ohlc_UnavailableNotCached_AvailableCached() {
    given(candleRepository.findBySymbolAndDate(SYMBOL, DATE))
      .willReturn(Optional.empty())
      .willReturn(Optional.of(candle()));

    assertThat(candleService.getOHLCPrice(SYMBOL, DATE).isAvailable()).isFalse();
    assertThat(candleService.getOHLCPrice(SYMBOL, DATE).isAvailable()).isTrue();
    assertThat(candleService.getOHLCPrice(SYMBOL, DATE).isAvailable()).isTrue();

    verify(candleRepository, times(2)).findBySymbolAndDate(SYMBOL, DATE);
  }

  @Test
  @DisplayName("OHLC: 캐시를 비우면 다음 조회는 저장소에서 다시 읽는다")
  void ohlc_EvictedReadsAgain() {
    given(candleRepository.findBySymbolAndDate(SYMBOL, DATE)).willReturn(Optional.of(candle()));

    candleService.getOHLCPrice(SYMBOL, DATE);
    candleService.getOHLCPrice(SYMBOL, DATE);
    candleService.evictCandleCaches();
    candleService.getOHLCPrice(SYMBOL, DATE);

    verify(candleRepository, times(2)).findBySymbolAndDate(SYMBOL, DATE);
  }

  @Test
  @DisplayName("OHLC: 종목의 날짜만 비우면 그 날짜만 다시 읽고 다른 날짜 · 종목은 캐시에서 준다")
  void ohlc_EvictSymbolDates_OnlyThoseReadAgain() {
    LocalDate other = DATE.plusDays(1);
    given(candleRepository.findBySymbolAndDate(SYMBOL, DATE)).willReturn(Optional.of(candle()));
    given(candleRepository.findBySymbolAndDate(SYMBOL, other)).willReturn(Optional.of(candle()));
    given(candleRepository.findBySymbolAndDate("MSFT", DATE)).willReturn(Optional.of(candle()));
    candleService.getOHLCPrice(SYMBOL, DATE);
    candleService.getOHLCPrice(SYMBOL, other);
    candleService.getOHLCPrice("MSFT", DATE);

    candleService.evictOhlc("aapl", List.of(DATE));
    candleService.getOHLCPrice(SYMBOL, DATE);
    candleService.getOHLCPrice(SYMBOL, other);
    candleService.getOHLCPrice("MSFT", DATE);

    verify(candleRepository, times(2)).findBySymbolAndDate(SYMBOL, DATE);
    verify(candleRepository, times(1)).findBySymbolAndDate(SYMBOL, other);
    verify(candleRepository, times(1)).findBySymbolAndDate("MSFT", DATE);
  }

  @Test
  @DisplayName("OHLC: 비울 날짜가 상한보다 많으면 일자별 캐시 전체를 비운다")
  void ohlc_EvictManyDates_ClearsAll() {
    given(candleRepository.findBySymbolAndDate("MSFT", DATE)).willReturn(Optional.of(candle()));
    candleService.getOHLCPrice("MSFT", DATE);

    candleService.evictOhlc(SYMBOL, java.util.stream.Stream.iterate(DATE, d -> d.minusDays(1))
      .limit(CandleServiceImpl.MAX_OHLC_KEY_EVICTS + 1).toList());
    candleService.getOHLCPrice("MSFT", DATE);

    verify(candleRepository, times(2)).findBySymbolAndDate("MSFT", DATE);
  }

  @Test
  @DisplayName("배당수익률 정렬 순서만 비우면 다시 계산하고 일자별 캔들 캐시는 그대로다")
  void dividendYieldOrder_EvictedAlone() {
    DividendYieldRule rule = new DividendYieldRule(DATE, new BigDecimal("0.20"), new BigDecimal("0.50"));
    given(assetRepository.findListedCloses("ALL")).willReturn(List.of(new ListedClose("KO", BigDecimal.TEN)));
    given(candleRepository.findBySymbolAndDate(SYMBOL, DATE)).willReturn(Optional.of(candle()));
    dividendYieldOrder.symbols("ALL", false, rule);
    candleService.getOHLCPrice(SYMBOL, DATE);

    candleService.evictDividendYieldOrder();
    dividendYieldOrder.symbols("ALL", false, rule);
    candleService.getOHLCPrice(SYMBOL, DATE);

    verify(assetRepository, times(2)).findListedCloses("ALL");
    verify(candleRepository, times(1)).findBySymbolAndDate(SYMBOL, DATE);
  }

  @Test
  @DisplayName("배당수익률 정렬 순서는 캐시하고, 캔들 캐시를 비우면 다시 계산한다")
  void dividendYieldOrder_CachedUntilEvicted() {
    DividendYieldRule rule = new DividendYieldRule(DATE, new BigDecimal("0.20"), new BigDecimal("0.50"));
    given(assetRepository.findListedCloses("ALL")).willReturn(List.of(new ListedClose("KO", BigDecimal.TEN)));

    dividendYieldOrder.symbols("ALL", false, rule);
    dividendYieldOrder.symbols("ALL", false, rule);
    candleService.evictCandleCaches();
    dividendYieldOrder.symbols("ALL", false, rule);

    verify(assetRepository, times(2)).findListedCloses("ALL");
  }

  @Test
  @DisplayName("현재가: 시세 없음은 캐시하지 않아 데이터가 들어오면 바로 보이고, 시세 있음은 캐시한다")
  void currentPrice_UnavailableNotCached_AvailableCached() {
    given(candleRepository.findLatestBySymbol(SYMBOL))
      .willReturn(Optional.empty())
      .willReturn(Optional.of(candle()));
    given(candleRepository.findLatestBySymbolBeforeDate(SYMBOL, DATE)).willReturn(Optional.empty());
    given(assetRepository.findById(SYMBOL)).willReturn(Optional.empty());

    assertThat(candleService.getCurrentPrice(SYMBOL).isAvailable()).isFalse();
    assertThat(candleService.getCurrentPrice(SYMBOL).isAvailable()).isTrue();
    assertThat(candleService.getCurrentPrice(SYMBOL).isAvailable()).isTrue();

    verify(candleRepository, times(2)).findLatestBySymbol(SYMBOL);
  }
}
