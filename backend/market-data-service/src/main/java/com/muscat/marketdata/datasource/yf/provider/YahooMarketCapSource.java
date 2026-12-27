package com.muscat.marketdata.datasource.yf.provider;

import com.muscat.marketdata.datasource.common.MarketDataProvider.MarketCapSource;
import com.muscat.marketdata.datasource.common.MarketDataProvider.MarketCaps;
import com.muscat.marketdata.datasource.sec.CommonStockRule;
import com.muscat.marketdata.datasource.sec.DepositaryRatios;
import com.muscat.marketdata.datasource.sec.SecSharesClient;
import com.muscat.marketdata.datasource.sec.SecSharesClient.IssuerShares;
import com.muscat.marketdata.domain.entity.Asset;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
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

  // 주식 수 · 종가가 둘 다 있는 보통주만(보통주가 아니면 주식 수와 상관없이 시가총액 없음)
  @Override
  public MarketCaps fetchMarketCaps(List<Asset> assets) {
    Map<String, IssuerShares> shares;
    try {
      shares = secSharesClient.sharesByTicker(LocalDate.now(clock));
    } catch (Exception e) {
      log.error("[YF-시총] SEC 주식 수 호출 실패: {}", e.getMessage());
      return MarketCaps.of(Map.of());
    }

    Map<String, Long> found = new HashMap<>();
    Map<String, LocalDate> sharesAsOf = new HashMap<>();
    Set<String> none = new HashSet<>();
    for (Asset asset : assets) {
      String symbol = asset.getSymbol().toUpperCase(Locale.ROOT);
      IssuerShares issuer = shares.get(symbol);
      if (issuer == null) {
        continue;
      }
      if (!CommonStockRule.isCommonStock(issuer, symbol, asset.getName())) {
        none.add(symbol);
        continue;
      }
      BigDecimal close = asset.getLatestClose();
      if (close != null && issuer.count() > 0) {
        found.put(symbol, close.multiply(BigDecimal.valueOf(issuer.count()))
          .divide(DepositaryRatios.of(symbol), 0, RoundingMode.HALF_UP).longValue());
        if (issuer.asOf() != null) {
          sharesAsOf.put(symbol, issuer.asOf());
        }
      }
    }
    log.info("[YF-시총] SEC 주식 수 × 종가: {}/{}개 종목, 보통주가 아닌 종목 {}개", found.size(), assets.size(), none.size());
    return new MarketCaps(found, none, sharesAsOf);
  }
}
