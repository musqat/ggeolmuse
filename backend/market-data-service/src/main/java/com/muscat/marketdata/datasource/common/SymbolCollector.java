package com.muscat.marketdata.datasource.common;

import com.muscat.marketdata.common.enums.InactiveReason;
import com.muscat.marketdata.domain.entity.Asset;
import com.muscat.marketdata.domain.port.AssetEventPort;
import com.muscat.marketdata.domain.repository.AssetRepository;
import com.muscat.marketdata.domain.service.CandleService;
import com.muscat.marketdata.domain.service.support.TaskRuns;
import jakarta.annotation.PostConstruct;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Async;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

// 종목 자동 수집(이벤트 기반): 목록은 SymbolCatalog, 캔들 · 배당은 Kafka 이벤트로 켜진 공급원이 채움
@Slf4j
@Component
@RequiredArgsConstructor
public class SymbolCollector {

  // 종목 목록은 공통 카탈로그에서
  private final SymbolCatalog symbolCatalog;
  private final AssetRepository assetRepository;
  private final AssetEventPort assetEventPort;
  private final CandleService candleService;
  private final TaskRuns taskRuns;
  private final Clock clock;

  @Value("${marketdata.symbol-collection.enabled:false}")
  private boolean enabled;

  @Value("${marketdata.symbol-collection.lookback-days:365}")
  private int lookbackDays;

  // 수집 종목 수 상한(0 = 무제한, 로컬에서 전체 약 6700 수집이 무거울 때 상위 N개만)
  @Value("${marketdata.symbol-collection.max-symbols:0}")
  private int maxCollectSymbols;


  // 트랜잭션 없음(걸면 저장이 커밋 때 한꺼번에 나가 한 종목 실패가 전부를 되돌리고 이벤트는 커밋 전에 나감)
  @EventListener(ApplicationReadyEvent.class)
  @Async
  @SchedulerLock(
    name = "YF_SymbolCollector_collectSymbols",
    lockAtMostFor = "30m",
    lockAtLeastFor = "10s"
  )
  public void collectSymbols() {
    if (!enabled) {
      log.info("[종목수집] 비활성화됨 (marketdata.symbol-collection.enabled=false)");
      return;
    }

    LocalDate to = LocalDate.now(clock);
    LocalDate from = to.minusDays(lookbackDays);

    // 지수를 뺀 기존 종목 수
    long existingCount = assetRepository.countByAssetTypeNot(Asset.INDEX_TYPE);

    // 기존 종목이 있으면 기동 때 발행 없음(전 종목 발행은 재기동마다 3천만 행 갱신, 갱신은 캔들 스케줄러 몫)
    if (existingCount > 0) {
      log.info("[종목수집] 기존 {}개 종목 발견 - 기동 시 수집은 건너뛴다", existingCount);
      collectNewlyListed(from, to);
      return;
    }

    // 기존 심볼이 없으면 새로 로드
    log.info("[종목수집] 신규 종목 로드 시작");

    try {
      List<Asset> symbols = symbolCatalog.fetchAll();

      if (symbols.isEmpty()) {
        log.warn("[종목수집] 실패: 종목을 찾을 수 없음");
        return;
      }

      // 수집 상한 적용: 시가총액 desc 정렬 후 상위 N개 (거래소 무관, AAPL/MSFT 등 대형주 포함)
      if (maxCollectSymbols > 0 && symbols.size() > maxCollectSymbols) {
        symbols = symbols.stream()
          .sorted(java.util.Comparator.comparingLong(
            (Asset a) -> a.getMarketCap() == null ? 0L : a.getMarketCap()).reversed())
          .limit(maxCollectSymbols)
          .toList();
        log.info("[종목수집] 수집 상한 적용: 시총 상위 {}개만 수집", maxCollectSymbols);
      }

      log.info("[종목수집] 종목 로드 완료: {}개", symbols.size());

      int savedCount = 0;
      int eventCount = 0;

      for (Asset asset : symbols) {
        try {
          // Asset 저장
          Asset saved = assetRepository.save(asset);
          savedCount++;

          // Kafka 이벤트 발행 (비동기 캔들 수집)
          assetEventPort.publishAssetCreated(
            saved,
            true,           // collectData
            from,
            to,
            true            // includeDividends
          );
          eventCount++;

          if (savedCount % 100 == 0) {
            log.info("[종목수집] 진행 중: {}/{} 저장 완료", savedCount, symbols.size());
          }

        } catch (Exception e) {
          log.error("[종목수집] 실패: symbol={}, error={}", asset.getSymbol(), e.getMessage());
        }
      }

      log.info("[종목수집] 완료: Asset {}개 저장, Kafka 이벤트 {}개 발행", savedCount, eventCount);

    } catch (Exception e) {
      log.error("[종목수집] 전체 실패", e);
    }
  }

  // 상장 목록 확인(캔들 07:30 뒤 · 시가총액 10:00 앞)
  @Scheduled(cron = "${yahoo.scheduler.symbol.cron:0 0 8 * * MON-FRI}",
    zone = "${yahoo.scheduler.zone:Asia/Seoul}")
  @SchedulerLock(name = "yfCollectNewlyListed", lockAtMostFor = "20m", lockAtLeastFor = "1m")
  public void collectNewlyListedDaily() {
    if (!enabled) {
      log.info("[신규종목] 비활성화됨 (marketdata.symbol-collection.enabled=false)");
      return;
    }

    LocalDate to = LocalDate.now(clock);
    LocalDate from = to.minusDays(lookbackDays);

    log.info("[신규종목] 일일 확인 시작");
    if (collectNewlyListed(from, to)) {
      taskRuns.succeeded(TaskRuns.NEW_LISTING);
    }
  }

  // 켜져 있을 때만 신규 상장 확인을 마지막 성공 시각 지표에 올림
  @PostConstruct
  void watchDailyTask() {
    if (enabled) {
      taskRuns.watch(TaskRuns.NEW_LISTING);
    }
  }

  // 목록 이름 갱신 · 목록에서 빠진 종목 내림 · 걸러진 종목 비활성 · 다시 나온 폐지 종목 되살림 · 일봉 끊긴 종목 수집 요청 · DB 에 없는 심볼 추가(목록 조회가 실패해도 예외를 밖으로 내지 않음, 목록을 받아 처리했으면 true)
  private boolean collectNewlyListed(LocalDate from, LocalDate to) {
    try {
      SymbolCatalog.Listing listing = symbolCatalog.fetchListing();
      // 카탈로그가 중복 제거 · 보통주 필터까지 마친 목록
      List<Asset> fetched = listing.assets();

      if (fetched.isEmpty()) {
        log.warn("[신규종목] 목록이 비어 있어 건너뛴다");
        return false;
      }

      List<Asset> stored = assetRepository.findAll();
      Map<String, Asset> known = stored.stream()
        .collect(Collectors.toMap(Asset::getSymbol, a -> a, (first, dup) -> first));

      refreshListingNames(fetched, known);
      delistMissing(listing, stored);
      restoreRelisted(listing, stored);
      recollectNoCandles(listing, stored, from, to);

      // 경계에서 한 번 더 거르는 중복
      Set<String> seen = new java.util.HashSet<>();
      List<Asset> newcomers = fetched.stream()
        .filter(a -> !known.containsKey(a.getSymbol()))
        .filter(a -> seen.add(a.getSymbol()))
        .toList();

      if (newcomers.isEmpty()) {
        log.info("[신규종목] 조회 {}개, 신규 없음", fetched.size());
        return true;
      }

      int saved = 0;
      for (Asset asset : newcomers) {
        try {
          Asset persisted = assetRepository.save(asset);
          assetEventPort.publishAssetCreated(persisted, true, from, to, true);
          saved++;
        } catch (Exception e) {
          log.error("[신규종목] 저장 실패: symbol={}, error={}",
            asset.getSymbol(), e.getMessage());
        }
      }

      log.info("[신규종목] 조회 {}개 중 {}개 추가", fetched.size(), saved);
      return true;

    } catch (Exception e) {
      log.error("[신규종목] 실패", e);
      return false;
    }
  }

  // 상장폐지로 내렸던 종목 가운데 거른 목록에 다시 나온 것 되살림(폐지일 없이 꺼 둔 종목 · 관리자가 지운 종목 · 일봉이 끊긴 종목은 둠)
  private void restoreRelisted(SymbolCatalog.Listing listing, List<Asset> stored) {
    Set<String> kept = listing.assets().stream()
      .map(Asset::getSymbol)
      .collect(Collectors.toSet());
    List<Asset> relisted = stored.stream()
      .filter(a -> !Boolean.TRUE.equals(a.getActive()) && a.getDelistedDate() != null)
      .filter(a -> a.getInactiveReason() != InactiveReason.ADMIN_DELETED
        && a.getInactiveReason() != InactiveReason.NO_CANDLES)
      .filter(a -> kept.contains(a.getSymbol()))
      .toList();
    if (relisted.isEmpty()) {
      return;
    }
    relisted.forEach(Asset::restore);
    assetRepository.saveAll(relisted);
    candleService.evictDividendYieldOrder();
    log.info("[종목목록] 목록에 다시 나온 폐지 종목 {}개 되살림: {}", relisted.size(),
      relisted.stream().map(Asset::getSymbol).toList());
  }

  // 일봉 끊김으로 내린 종목 가운데 거른 목록에 있는 것만 배당 없이 일봉 수집 요청(한 종목 발행이 실패해도 나머지는 계속)
  private void recollectNoCandles(SymbolCatalog.Listing listing, List<Asset> stored, LocalDate from, LocalDate to) {
    Set<String> kept = listing.assets().stream()
      .map(Asset::getSymbol)
      .collect(Collectors.toSet());
    List<Asset> stale = stored.stream()
      .filter(a -> a.getInactiveReason() == InactiveReason.NO_CANDLES && kept.contains(a.getSymbol()))
      .toList();
    for (Asset asset : stale) {
      try {
        assetEventPort.publishAssetCreated(asset, true, from, to, false);
      } catch (Exception e) {
        log.warn("[일봉끊김] 수집 요청 실패: symbol={}, error={}", asset.getSymbol(), e.getMessage());
      }
    }
    if (!stale.isEmpty()) {
      log.info("[일봉끊김] 목록에 있는 일봉 끊긴 종목 {}개 수집 요청", stale.size());
    }
  }

  // 거르기 전 상장 목록에 없는 활성 종목 내림 · 걸러진 활성 종목 비활성(목록 이름이 없는 관리자 추가 종목 · 지수는 둠)
  private void delistMissing(SymbolCatalog.Listing listing, List<Asset> stored) {
    if (!listing.complete()) {
      log.info("[상장폐지] 상한 · 대체 목록이라 건너뛴다");
      return;
    }

    Set<String> listed = listing.listedSymbols();
    List<Asset> active = stored.stream()
      .filter(a -> Boolean.TRUE.equals(a.getActive()))
      .filter(a -> !Asset.INDEX_TYPE.equals(a.getAssetType()))
      .toList();

    // 활성 종목의 절반 미만이면 목록 조회 이상으로 보고 멈춤
    if (listed.size() < active.size() * 0.5) {
      log.warn("[상장폐지] 목록 {}개가 활성 {}개의 절반 미만이라 내리지 않는다", listed.size(), active.size());
      return;
    }

    List<Asset> missing = active.stream()
      .filter(a -> a.getSourceName() != null && !listed.contains(a.getSymbol()))
      .toList();

    // 목록에는 있지만 보통주 · ETF 가 아니라 걸러진 활성 종목(아직 상장이라 폐지일 없이 비활성)
    Set<String> kept = listing.assets().stream()
      .map(Asset::getSymbol)
      .collect(Collectors.toSet());
    List<Asset> filtered = active.stream()
      .filter(a -> a.getSourceName() != null && listed.contains(a.getSymbol()) && !kept.contains(a.getSymbol()))
      .toList();

    if (missing.isEmpty() && filtered.isEmpty()) {
      return;
    }

    LocalDate today = LocalDate.now(clock);
    missing.forEach(a -> a.delist(today));
    filtered.forEach(a -> a.deactivate(InactiveReason.NAME_RULE));
    assetRepository.saveAll(Stream.concat(missing.stream(), filtered.stream()).toList());
    candleService.evictDividendYieldOrder();
    if (!missing.isEmpty()) {
      log.info("[상장폐지] 목록에 없는 활성 종목 {}개 내림: {}", missing.size(),
        missing.stream().map(Asset::getSymbol).toList());
    }
    if (!filtered.isEmpty()) {
      log.info("[종목목록] 보통주 · ETF 가 아닌 활성 종목 {}개 비활성: {}", filtered.size(),
        filtered.stream().map(Asset::getSymbol).toList());
    }
  }

  // 상장 목록 이름이 바뀐 기존 종목 따라 고침(손으로 고친 이름은 두고 목록 이름만 갱신)
  private void refreshListingNames(List<Asset> fetched, Map<String, Asset> known) {
    List<Asset> changed = new ArrayList<>();
    int renamed = 0;
    for (Asset listed : fetched) {
      Asset asset = known.get(listed.getSymbol());
      if (asset == null || listed.getName().equals(asset.getSourceName())) {
        continue;
      }
      if (asset.getSourceName() != null && asset.getSourceName().equals(asset.getName())) {
        asset.followListing(listed.getName(), listed.getAssetType());
        renamed++;
      }
      asset.recordSourceName(listed.getName());
      changed.add(asset);
    }
    if (!changed.isEmpty()) {
      assetRepository.saveAll(changed);
      log.info("[신규종목] 목록 이름이 바뀐 종목 {}개(이름 · 유형 갱신 {}개)", changed.size(), renamed);
    }
  }
}
