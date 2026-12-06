package com.muscat.marketdata.datasource.common;

import com.muscat.marketdata.datasource.common.MarketDataProvider.MarketCapSource;
import com.muscat.marketdata.domain.entity.Asset;
import com.muscat.marketdata.domain.repository.AssetRepository;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

// 시가총액 갱신(공급원에서 트랜잭션 밖으로 받고 바뀐 종목만 저장)
@Slf4j
@Component
@RequiredArgsConstructor
public class MarketCapUpdater {

  private final MarketCapSource marketCapSource;
  private final AssetRepository assetRepository;

  public int updateAll(List<Asset> assets) {
    log.info("[시총] 전체 업데이트 시작: {}개 종목", assets.size());
    Map<String, Long> caps = marketCapSource.fetchMarketCaps(assets.stream().map(Asset::getSymbol).toList());
    if (caps.isEmpty()) {
      log.warn("[시총] 시가총액 데이터 없음, 업데이트 중단");
      return 0;
    }

    List<Asset> changed = new ArrayList<>();
    for (Asset asset : assets) {
      Long marketCap = caps.get(asset.getSymbol());
      if (marketCap != null && marketCap > 0) {
        asset.updateMarketCap(marketCap);
        changed.add(asset);
      }
    }
    assetRepository.saveAll(changed);
    log.info("[시총] 전체 업데이트 완료: {}/{}개", changed.size(), assets.size());
    return changed.size();
  }

  // 공급원에 값이 없으면 false
  public boolean updateOne(String symbol) {
    String upper = symbol.toUpperCase();
    Long marketCap = marketCapSource.fetchMarketCaps(List.of(upper)).get(upper);
    if (marketCap == null || marketCap <= 0) {
      log.warn("[시총] 시가총액 없음: symbol={}", upper);
      return false;
    }

    assetRepository.findById(upper).ifPresent(asset -> {
      asset.updateMarketCap(marketCap);
      assetRepository.save(asset);
      log.info("[시총] 업데이트: symbol={}, marketCap={}", upper, marketCap);
    });
    return true;
  }
}
