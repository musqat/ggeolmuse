package com.muscat.marketdata.datasource.yf.provider;

import com.muscat.marketdata.datasource.common.MarketDataProvider.MarketCapSource;
import com.muscat.marketdata.datasource.yf.client.NasdaqScreenerClient;
import com.muscat.marketdata.datasource.yf.client.NasdaqScreenerParser;
import com.muscat.marketdata.domain.entity.Asset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

// NASDAQ Screener 로 받는 시가총액(Yahoo quote API 는 인증 필요)
@Slf4j
@Component
@ConditionalOnProperty(name = "marketdata.provider", havingValue = "yahoo")
@RequiredArgsConstructor
public class YahooMarketCapSource implements MarketCapSource {

  private final NasdaqScreenerClient nasdaqClient;
  private final NasdaqScreenerParser nasdaqParser;

  /**
   * NASDAQ Screener에서 전체 시가총액 조회 후 Map으로 반환
   */
  private Map<String, Long> fetchMarketCapMap() {
    Map<String, Long> marketCapMap = new HashMap<>();

    try {
      // NYSE 종목
      String nyseJson = nasdaqClient.getAllStocks("nyse", "mega,large,mid,small");
      List<Asset> nyseAssets = nasdaqParser.parseStocks(nyseJson);
      nyseAssets.stream()
        .filter(a -> a.getMarketCap() != null)
        .forEach(a -> marketCapMap.put(a.getSymbol(), a.getMarketCap()));

      Thread.sleep(500);

      // NASDAQ 종목
      String nasdaqJson = nasdaqClient.getAllStocks("nasdaq", "mega,large,mid,small");
      List<Asset> nasdaqAssets = nasdaqParser.parseStocks(nasdaqJson);
      nasdaqAssets.stream()
        .filter(a -> a.getMarketCap() != null)
        .forEach(a -> marketCapMap.put(a.getSymbol(), a.getMarketCap()));

      log.info("[YF-시총] NASDAQ Screener 수집 완료: {}개 종목", marketCapMap.size());
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    } catch (Exception e) {
      log.error("[YF-시총] NASDAQ Screener 호출 실패: {}", e.getMessage());
    }

    return marketCapMap;
  }

  // 두 거래소 목록을 한 번 받아 요청한 종목만 고름
  @Override
  public Map<String, Long> fetchMarketCaps(List<String> symbols) {
    Map<String, Long> all = fetchMarketCapMap();
    Map<String, Long> found = new HashMap<>();
    for (String symbol : symbols) {
      Long marketCap = all.get(symbol.toUpperCase());
      if (marketCap != null) {
        found.put(symbol.toUpperCase(), marketCap);
      }
    }
    return found;
  }
}
