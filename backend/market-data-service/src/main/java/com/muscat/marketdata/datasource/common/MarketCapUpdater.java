package com.muscat.marketdata.datasource.common;

import com.muscat.marketdata.datasource.common.MarketDataProvider.MarketCapSource;
import com.muscat.marketdata.datasource.common.MarketDataProvider.MarketCaps;
import com.muscat.marketdata.domain.entity.Asset;
import com.muscat.marketdata.domain.repository.AssetRepository;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

// 시가총액 갱신(공급원에서 트랜잭션 밖으로 받고 받은 종목의 시가총액 칸만 바꿈)
@Slf4j
@Component
public class MarketCapUpdater {

  // 저장된 값보다 이만큼 넘게 오른 값은 받은 쪽 오류로 보고 건너뜀(내리는 값은 바로잡기라 저장)
  static final long MAX_JUMP = 10;

  private final MarketCapSource marketCapSource;
  private final AssetRepository assetRepository;
  // 마지막 전체 갱신에서 넘긴 종목 가운데 바꾼 비율
  private volatile double coverage;

  public MarketCapUpdater(MarketCapSource marketCapSource, AssetRepository assetRepository, MeterRegistry registry) {
    this.marketCapSource = marketCapSource;
    this.assetRepository = assetRepository;
    Gauge.builder("marketdata.market.cap.coverage", this, updater -> updater.coverage)
      .description("마지막 시가총액 전체 갱신에서 바꾼 종목 비율(0 ~ 1)")
      .register(registry);
  }

  public int updateAll(List<Asset> assets) {
    log.info("[시총] 전체 업데이트 시작: {}개 종목", assets.size());
    MarketCaps fetched = marketCapSource.fetchMarketCaps(assets);
    Map<String, Long> caps = fetched.found();
    if (caps.isEmpty()) {
      log.warn("[시총] 시가총액 데이터 없음, 업데이트 중단");
      coverage = 0;
      return 0;
    }

    // 읽어 둔 종목을 통째로 저장하면 그 사이 바뀐 최신 종가 · 활성 여부를 옛 값으로 덮음
    int changed = 0;
    int cleared = 0;
    List<String> jumped = new ArrayList<>();
    for (Asset asset : assets) {
      if (fetched.none().contains(asset.getSymbol())) {
        cleared += clearStored(asset);
        continue;
      }
      Long marketCap = caps.get(asset.getSymbol());
      if (marketCap == null || marketCap <= 0) {
        continue;
      }
      if (jumpsTooHigh(asset, marketCap)) {
        jumped.add(asset.getSymbol());
        continue;
      }
      changed += assetRepository.updateMarketCap(asset.getSymbol(), marketCap);
    }
    coverage = assets.isEmpty() ? 0 : (double) changed / assets.size();
    if (!jumped.isEmpty()) {
      log.warn("[시총] 저장된 값의 {}배 넘게 올라 건너뜀: {}개 {}", MAX_JUMP, jumped.size(),
        jumped.subList(0, Math.min(20, jumped.size())));
    }
    log.info("[시총] 전체 업데이트 완료: {}/{}개, 보통주가 아니라 비움 {}개", changed, assets.size(), cleared);
    return changed;
  }

  // 저장된 종목이 없거나 공급원에 값이 없거나 저장된 값보다 크게 오르면 false
  public boolean updateOne(String symbol) {
    String upper = symbol.toUpperCase();
    Optional<Asset> asset = assetRepository.findById(upper);
    if (asset.isEmpty()) {
      return false;
    }
    MarketCaps fetched = marketCapSource.fetchMarketCaps(List.of(asset.get()));
    if (fetched.none().contains(upper)) {
      clearStored(asset.get());
      log.warn("[시총] 보통주가 아니라 시가총액 없음: symbol={}", upper);
      return false;
    }
    Long marketCap = fetched.found().get(upper);
    if (marketCap == null || marketCap <= 0) {
      log.warn("[시총] 시가총액 없음: symbol={}", upper);
      return false;
    }
    if (jumpsTooHigh(asset.get(), marketCap)) {
      log.warn("[시총] 저장된 값 {} 의 {}배 넘게 올라 건너뜀: symbol={}, marketCap={}", asset.get().getMarketCap(), MAX_JUMP,
        upper, marketCap);
      return false;
    }

    if (assetRepository.updateMarketCap(upper, marketCap) > 0) {
      log.info("[시총] 업데이트: symbol={}, marketCap={}", upper, marketCap);
    }
    return true;
  }

  // 저장된 시가총액이 있으면 비움(바꾼 행 수)
  private int clearStored(Asset asset) {
    return asset.getMarketCap() == null ? 0 : assetRepository.clearMarketCap(asset.getSymbol());
  }

  // 저장된 값이 있고 새 값이 그 MAX_JUMP 배를 넘는지
  static boolean jumpsTooHigh(Asset asset, long marketCap) {
    Long stored = asset.getMarketCap();
    return stored != null && stored > 0 && marketCap > stored * MAX_JUMP;
  }
}
