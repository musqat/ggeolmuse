package com.muscat.marketdata.datasource.alphavantage.provider;

import com.muscat.marketdata.datasource.alphavantage.client.AlphaVantageClient;
import com.muscat.marketdata.datasource.alphavantage.client.AlphaVantageRateLimiter;
import com.muscat.marketdata.datasource.common.AssetTypeRule;
import com.muscat.marketdata.datasource.common.MarketDataProvider;
import com.muscat.marketdata.domain.entity.Asset;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

/**
 * AlphaVantage 종목 정보 소스
 */
@Slf4j
@Component
@org.springframework.boot.autoconfigure.condition.ConditionalOnProperty(
  name = "marketdata.provider",
  havingValue = "alphavantage"
)
@RequiredArgsConstructor
public class AlphaVantageSymbolSource implements MarketDataProvider.AssetInfoSource {

  private final AlphaVantageClient client;
  private final AlphaVantageRateLimiter rateLimiter;

  @Override
  public Asset getAsset(String symbol) {
    rateLimiter.waitIfNeeded();

    JsonNode response = client.get("OVERVIEW", Map.of("symbol", symbol));

    if (!response.has("Symbol")) {
      return null;
    }

    return Asset.builder()
      .symbol(getString(response, "Symbol"))
      .name(getString(response, "Name"))
      .country(mapCountry(getString(response, "Country")))
      .currency(getString(response, "Currency"))
      .assetType(AssetTypeRule.resolve("ETF".equals(getString(response, "AssetType")), getString(response, "Name")))
      .marketCap(getLong(response, "MarketCapitalization"))
      .build();
  }

  private String getString(JsonNode node, String field) {
    return node.has(field) ? node.get(field).asText() : null;
  }

  private Long getLong(JsonNode node, String field) {
    if (!node.has(field)) return null;
    try {
      return Long.parseLong(node.get(field).asText());
    } catch (Exception e) {
      return null;
    }
  }

  private String mapCountry(String country) {
    if (country == null) return "US";
    if (country.contains("United States") || country.equals("USA")) return "US";
    if (country.contains("Korea")) return "KR";
    if (country.length() == 2) return country;
    return country.substring(0, 2).toUpperCase();
  }

}
