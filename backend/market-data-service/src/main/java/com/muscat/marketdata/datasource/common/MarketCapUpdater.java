package com.muscat.marketdata.datasource.common;

import com.muscat.marketdata.datasource.common.MarketDataProvider.MarketCapSource;
import com.muscat.marketdata.domain.entity.Asset;
import com.muscat.marketdata.domain.repository.AssetRepository;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

// 시가총액 갱신(공급원에서 트랜잭션 밖으로 받고 받은 종목의 시가총액 칸만 바꿈)
@Slf4j
@Component
@RequiredArgsConstructor
public class MarketCapUpdater {

  private final MarketCapSource marketCapSource;
  private final AssetRepository assetRepository;

  public int updateAll(List<Asset> assets) {
    log.info("[시총] 전체 업데이트 시작: {}개 종목", assets.size());
    Map<String, Long> caps = marketCapSource.fetchMarketCaps(assets);
    if (caps.isEmpty()) {
      log.warn("[시총] 시가총액 데이터 없음, 업데이트 중단");
      return 0;
    }

    // 읽어 둔 종목을 통째로 저장하면 그 사이 바뀐 최신 종가 · 활성 여부를 옛 값으로 덮음
    int changed = 0;
    for (Asset asset : assets) {
      Long marketCap = caps.get(asset.getSymbol());
      if (marketCap != null && marketCap > 0) {
        changed += assetRepository.updateMarketCap(asset.getSymbol(), marketCap);
      }
    }
    log.info("[시총] 전체 업데이트 완료: {}/{}개", changed, assets.size());
    return changed;
  }

  // 저장된 종목이 없거나 공급원에 값이 없으면 false
  public boolean updateOne(String symbol) {
    String upper = symbol.toUpperCase();
    Optional<Asset> asset = assetRepository.findById(upper);
    if (asset.isEmpty()) {
      return false;
    }
    Long marketCap = marketCapSource.fetchMarketCaps(List.of(asset.get())).get(upper);
    if (marketCap == null || marketCap <= 0) {
      log.warn("[시총] 시가총액 없음: symbol={}", upper);
      return false;
    }

    if (assetRepository.updateMarketCap(upper, marketCap) > 0) {
      log.info("[시총] 업데이트: symbol={}, marketCap={}", upper, marketCap);
    }
    return true;
  }
}
