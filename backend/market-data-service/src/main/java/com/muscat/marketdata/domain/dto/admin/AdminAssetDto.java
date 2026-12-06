package com.muscat.marketdata.domain.dto.admin;

import com.muscat.marketdata.domain.entity.Asset;
import java.math.BigDecimal;
import java.time.LocalDate;

// 관리자 화면의 종목 한 건(종목 테이블 칸 그대로)
public record AdminAssetDto(String symbol, String name, String country, String currency, String assetType,
                            Long marketCap, Boolean active, LocalDate delistedDate, BigDecimal latestClose,
                            LocalDate latestDate, LocalDate fullHistoryThrough, String sourceName) {

  public static AdminAssetDto from(Asset asset) {
    return new AdminAssetDto(asset.getSymbol(), asset.getName(), asset.getCountry(), asset.getCurrency(),
      asset.getAssetType(), asset.getMarketCap(), asset.getActive(), asset.getDelistedDate(), asset.getLatestClose(),
      asset.getLatestDate(), asset.getFullHistoryThrough(), asset.getSourceName());
  }
}
