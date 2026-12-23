package com.muscat.marketdata.datasource.alphavantage.provider;

import com.muscat.marketdata.datasource.alphavantage.client.AlphaVantageClient;
import com.muscat.marketdata.datasource.alphavantage.client.AlphaVantageRateLimiter;
import com.muscat.marketdata.datasource.common.MarketDataProvider.MarketCapSource;
import com.muscat.marketdata.datasource.common.MarketDataProvider.MarketCaps;
import com.muscat.marketdata.domain.entity.Asset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

// AlphaVantage 시가총액(종목마다 OVERVIEW, 호출 간격 제한을 지킴)
@Slf4j
@Component
@ConditionalOnProperty(
  name = "marketdata.provider",
  havingValue = "alphavantage"
)
@RequiredArgsConstructor
public class AlphaVantageMarketCapSource implements MarketCapSource {

  private final AlphaVantageClient client;
  private final AlphaVantageRateLimiter rateLimiter;

  // 한 종목 실패는 건너뛰고 나머지를 이어 받음
  @Override
  public MarketCaps fetchMarketCaps(List<Asset> assets) {
    Map<String, Long> found = new HashMap<>();
    for (Asset asset : assets) {
      String symbol = asset.getSymbol();
      try {
        Long marketCap = fetchMarketCap(symbol);
        if (marketCap != null) {
          found.put(symbol.toUpperCase(), marketCap);
        }
      } catch (Exception e) {
        log.warn("[AV-MarketCap] 건너뜀: symbol={}", symbol);
      }
    }
    return MarketCaps.of(found);
  }

  /**
   * OVERVIEW API를 통해 특정 종목의 시가총액 조회
   */
  private Long fetchMarketCap(String symbol) {
    rateLimiter.waitIfNeeded();

    try {
      JsonNode response = client.get("OVERVIEW", Map.of("symbol", symbol));

      if (!response.has("Symbol")) {
        log.warn("[AV-MarketCap] 종목 정보 없음: {}", symbol);
        return null;
      }

      if (response.has("MarketCapitalization")) {
        String marketCapStr = response.get("MarketCapitalization").asText();
        try {
          return Long.parseLong(marketCapStr);
        } catch (NumberFormatException e) {
          log.warn("[AV-MarketCap] 시가총액 파싱 실패: symbol={}, value={}",
            symbol, marketCapStr);
          return null;
        }
      }

      return null;

    } catch (Exception e) {
      log.error("[AV-MarketCap] API 호출 실패: symbol={}", symbol, e);
      throw e;
    }
  }
}
