package com.muscat.marketdata.datasource.common;

import com.muscat.marketdata.datasource.common.MarketDataProvider.MarketCapSource;
import com.muscat.marketdata.datasource.common.MarketDataProvider.MarketCaps;
import com.muscat.marketdata.domain.entity.Asset;
import com.muscat.marketdata.domain.entity.Candle;
import com.muscat.marketdata.domain.repository.AssetRepository;
import com.muscat.marketdata.domain.repository.CandleRepository;
import com.muscat.marketdata.domain.service.support.TaskRuns;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

// 시가총액 갱신(공급원에서 트랜잭션 밖으로 받고 받은 종목의 시가총액 칸만 바꿈)
@Slf4j
@Component
public class MarketCapUpdater {

  // 전체 갱신에서 저장된 값보다 이만큼 넘게 오른 값은 받은 쪽 오류로 보고 건너뜀(내리는 값은 바로잡기라 저장)
  static final long MAX_JUMP = 10;
  // 전체 갱신의 성공으로 보는 비율(SEC 로 약 0.45, Nasdaq 때 약 0.52)
  static final double MIN_COVERAGE = 0.3;

  private final MarketCapSource marketCapSource;
  private final AssetRepository assetRepository;
  private final CandleRepository candleRepository;
  private final TaskRuns taskRuns;
  // 마지막 전체 갱신에서 넘긴 종목 가운데 바꾼 비율
  private volatile double coverage;
  // 마지막 전체 갱신에서 너무 크게 올라 건너뛴 종목 수
  private volatile int skipped;

  public MarketCapUpdater(MarketCapSource marketCapSource, AssetRepository assetRepository,
                          CandleRepository candleRepository, TaskRuns taskRuns, MeterRegistry registry) {
    this.marketCapSource = marketCapSource;
    this.assetRepository = assetRepository;
    this.candleRepository = candleRepository;
    this.taskRuns = taskRuns;
    Gauge.builder("marketdata.market.cap.coverage", this, updater -> updater.coverage)
      .description("마지막 시가총액 전체 갱신에서 바꾼 종목 비율(0 ~ 1)")
      .register(registry);
    Gauge.builder("marketdata.market.cap.skipped", this, updater -> updater.skipped)
      .description("마지막 시가총액 전체 갱신에서 저장된 값의 10배 넘게 올라 건너뛴 종목 수")
      .register(registry);
  }

  // 바꾼 비율이 MIN_COVERAGE 이상이면 시가총액 작업의 성공 시각을 남김
  public int updateAll(List<Asset> assets) {
    log.info("[시총] 전체 업데이트 시작: {}개 종목", assets.size());
    MarketCaps fetched = marketCapSource.fetchMarketCaps(assets);
    Map<String, Long> caps = withSplits(assets, fetched);
    if (caps.isEmpty()) {
      log.warn("[시총] 시가총액 데이터 없음, 업데이트 중단");
      coverage = 0;
      skipped = 0;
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
        jumped.add(asset.getSymbol() + " " + asset.getMarketCap() + " → " + marketCap);
        continue;
      }
      changed += assetRepository.updateMarketCap(asset.getSymbol(), marketCap);
    }
    coverage = assets.isEmpty() ? 0 : (double) changed / assets.size();
    skipped = jumped.size();
    if (!jumped.isEmpty()) {
      log.warn("[시총] 저장된 값의 {}배 넘게 올라 건너뜀: {}개 {}", MAX_JUMP, jumped.size(),
        jumped.subList(0, Math.min(20, jumped.size())));
    }
    log.info("[시총] 전체 업데이트 완료: {}/{}개, 보통주가 아니라 비움 {}개", changed, assets.size(), cleared);
    if (coverage >= MIN_COVERAGE) {
      taskRuns.succeeded(TaskRuns.MARKET_CAP);
    }
    return changed;
  }

  // 관리자가 고른 한 종목이라 크게 오른 값도 저장(저장된 종목이 없거나 공급원에 값이 없으면 false)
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
    Long marketCap = withSplits(List.of(asset.get()), fetched).get(upper);
    if (marketCap == null || marketCap <= 0) {
      log.warn("[시총] 시가총액 없음: symbol={}", upper);
      return false;
    }

    if (assetRepository.updateMarketCap(upper, marketCap) > 0) {
      log.info("[시총] 업데이트: symbol={}, marketCap={}", upper, marketCap);
    }
    return true;
  }

  // 공시 주식 수를 종가와 같은 분할 기준으로 맞춘 시가총액(주식 수 기준일 뒤부터 최근 종가 날짜까지 난 분할 계수를 곱함)
  private Map<String, Long> withSplits(List<Asset> assets, MarketCaps fetched) {
    Map<String, LocalDate> asOf = fetched.sharesAsOf();
    if (asOf.isEmpty()) {
      return fetched.found();
    }
    Map<String, List<Candle>> splits = candleRepository.findSplitsSince(Collections.min(asOf.values())).stream()
      .collect(Collectors.groupingBy(Candle::getSymbol));
    Map<String, Long> caps = new HashMap<>(fetched.found());
    for (Asset asset : assets) {
      String symbol = asset.getSymbol();
      LocalDate sharesDate = asOf.get(symbol);
      LocalDate closeDate = asset.getLatestDate();
      if (sharesDate == null || closeDate == null || !splits.containsKey(symbol)) {
        continue;
      }
      BigDecimal factor = splits.get(symbol).stream()
        .filter(split -> split.getDate().isAfter(sharesDate) && !split.getDate().isAfter(closeDate))
        .map(Candle::getSplitCoefficient)
        .reduce(BigDecimal.ONE, BigDecimal::multiply);
      caps.computeIfPresent(symbol, (key, cap) -> factor.multiply(BigDecimal.valueOf(cap)).longValue());
    }
    return caps;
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
