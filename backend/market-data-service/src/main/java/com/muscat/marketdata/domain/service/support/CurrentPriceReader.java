package com.muscat.marketdata.domain.service.support;

import com.muscat.marketdata.config.MarketDataProperties;
import com.muscat.marketdata.domain.dto.StockPriceDto;
import com.muscat.marketdata.domain.entity.Candle;
import com.muscat.marketdata.domain.repository.AssetRepository;
import com.muscat.marketdata.domain.repository.CandleRepository;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Component;

// 종목 하나의 현재가(캐시를 거치도록 시세 서비스 밖의 빈으로 둠)
@Slf4j
@Component
@RequiredArgsConstructor
public class CurrentPriceReader {

  private final CandleRepository candleRepository;
  private final AssetRepository assetRepository;
  private final MarketDataProperties properties;

  @Cacheable(cacheNames = "currentPrice", key = "#symbol.toUpperCase()",
    unless = "#result == null || !#result.available")
  public StockPriceDto read(String symbol) {
    log.debug("현재가 조회 요청: symbol={}", symbol);

    String upperSymbol = symbol.toUpperCase();
    Optional<Candle> latestCandle = candleRepository.findLatestBySymbol(upperSymbol);

    if (latestCandle.isEmpty()) {
      log.warn("현재가 데이터 없음: symbol={}", symbol);
      return StockPriceDto.builder()
        .symbol(upperSymbol)
        .available(false)
        .build();
    }

    Candle c = latestCandle.get();

    // adjustedClose 사용 (주식 분할/배당 반영)
    BigDecimal currentPrice = c.getAdjustedClose() != null ? c.getAdjustedClose() : c.getClose();

    // 전일 데이터 조회 및 변화율 계산 (QueryDSL 사용)
    Optional<Candle> previousCandle = candleRepository
      .findLatestBySymbolBeforeDate(upperSymbol, c.getDate());

    BigDecimal previousClose = previousCandle
      .map(p -> p.getAdjustedClose() != null ? p.getAdjustedClose() : p.getClose())
      .orElse(currentPrice);
    BigDecimal changePercent = calculateChangePercent(currentPrice, previousClose);

    // Asset에서 name과 marketCap 조회
    var asset = assetRepository.findById(upperSymbol).orElse(null);
    String name = asset != null ? asset.getName() : null;
    Long marketCap = asset != null ? asset.getMarketCap() : null;
    boolean active = asset != null && Boolean.TRUE.equals(asset.getActive());

    // 주가 정보 DTO 생성 (adjustedClose 사용)
    StockPriceDto result = StockPriceDto.builder()
      .symbol(c.getSymbol())
      .name(name)
      .date(c.getDate())
      .currentPrice(currentPrice)
      .previousClose(previousClose)
      .changePercent(changePercent)
      .volume(c.getVolume())
      .currency(c.getCurrency())
      .marketCap(marketCap)
      .available(true)
      .active(active)
      .build();

    log.debug("현재가 조회 성공: symbol={}, price={}, previousClose={}, change={}%",
      symbol, c.getClose(), previousClose, changePercent);
    return result;
  }

  private BigDecimal calculateChangePercent(BigDecimal currentPrice, BigDecimal previousClose) {
    if (currentPrice == null || previousClose == null ||
      previousClose.compareTo(BigDecimal.ZERO) == 0) {
      return null;
    }

    return currentPrice.subtract(previousClose)
      .divide(previousClose, properties.getCalculation().getPercentScale(), RoundingMode.HALF_UP)
      .multiply(properties.getCalculation().getPercentageMultiplier());
  }
}
