package com.muscat.marketdata.datasource.yf.provider;

import com.muscat.marketdata.datasource.common.MarketDataProvider.MarketCapSource;
import com.muscat.marketdata.datasource.sec.DepositaryRatios;
import com.muscat.marketdata.datasource.sec.SecSharesClient;
import com.muscat.marketdata.domain.entity.Asset;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

// SEC 주식 수 × 저장된 최근 종가로 계산하는 시가총액(예탁증서는 증서 수로 바꿔 계산, Yahoo quote API 는 인증 필요)
@Slf4j
@Component
@ConditionalOnProperty(name = "marketdata.provider", havingValue = "yahoo")
@RequiredArgsConstructor
public class YahooMarketCapSource implements MarketCapSource {

  private final SecSharesClient secSharesClient;
  private final Clock clock;

  // 주식 수 · 종가가 둘 다 있는 종목만
  @Override
  public Map<String, Long> fetchMarketCaps(List<Asset> assets) {
    Map<String, Long> shares;
    try {
      shares = secSharesClient.sharesByTicker(LocalDate.now(clock));
    } catch (Exception e) {
      log.error("[YF-시총] SEC 주식 수 호출 실패: {}", e.getMessage());
      return Map.of();
    }

    Map<String, Long> found = new HashMap<>();
    for (Asset asset : assets) {
      String symbol = asset.getSymbol().toUpperCase(Locale.ROOT);
      Long count = shares.get(symbol);
      BigDecimal close = asset.getLatestClose();
      if (count != null && close != null) {
        found.put(symbol, close.multiply(BigDecimal.valueOf(count))
          .divide(DepositaryRatios.of(symbol), 0, RoundingMode.HALF_UP).longValue());
      }
    }
    log.info("[YF-시총] SEC 주식 수 × 종가: {}/{}개 종목", found.size(), assets.size());
    return found;
  }
}
