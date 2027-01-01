package com.muscat.marketdata.datasource.common;

import com.muscat.marketdata.common.enums.InactiveReason;
import com.muscat.marketdata.domain.entity.Asset;
import com.muscat.marketdata.domain.port.AssetEventPort;
import com.muscat.marketdata.domain.repository.AssetRepository;
import com.muscat.marketdata.domain.service.CandleService;
import com.muscat.marketdata.domain.service.support.ListingReconciliation;
import com.muscat.marketdata.domain.service.support.TaskRuns;
import jakarta.annotation.PostConstruct;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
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

  // 목록 이름 갱신 · 목록에서 빠진 종목 내림 · 걸러진 종목 비활성 · 다시 나온 폐지 종목 되살림 · 일봉 끊긴 종목 수집 요청 · DB 에 없는 심볼 추가와 전 기간 수집 요청(목록 조회가 실패해도 예외를 밖으로 내지 않음, 목록을 받아 처리했으면 true)
  private boolean collectNewlyListed(LocalDate from, LocalDate to) {
    try {
      SymbolCatalog.Listing listing = symbolCatalog.fetchListing();
      // 카탈로그가 중복 제거 · 보통주 필터까지 마친 목록
      List<Asset> fetched = listing.assets();

      if (fetched.isEmpty()) {
        log.warn("[신규종목] 목록이 비어 있어 건너뛴다");
        return false;
      }

      ListingReconciliation.Plan plan = ListingReconciliation.plan(
        fetched, listing.listedSymbols(), listing.complete(), assetRepository.findAll());

      followRenames(plan.renames());
      closeMissing(plan, listing.listedSymbols().size());
      restoreRelisted(plan.relisted(), from, to);
      recollectNoCandles(plan.withoutCandles(), from, to);

      List<Asset> newcomers = plan.newcomers();
      if (newcomers.isEmpty()) {
        log.info("[신규종목] 조회 {}개, 신규 없음", fetched.size());
        return true;
      }

      int saved = 0;
      for (Asset asset : newcomers) {
        try {
          Asset persisted = assetRepository.save(asset);
          assetEventPort.publishAssetCreated(persisted, true, SourceCandleUpdateService.FULL_HISTORY_FROM, to, true);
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

  // 상장폐지로 내렸던 종목 가운데 목록에 다시 나온 것을 되살리고 그동안의 일봉 수집 요청
  private void restoreRelisted(List<Asset> relisted, LocalDate from, LocalDate to) {
    if (relisted.isEmpty()) {
      return;
    }
    relisted.forEach(Asset::restore);
    assetRepository.saveAll(relisted);
    candleService.evictDividendYieldOrder();
    log.info("[종목목록] 목록에 다시 나온 폐지 종목 {}개 되살림: {}", relisted.size(), symbols(relisted));
    requestCandles(relisted, from, to);
  }

  // 배당 없이 일봉 수집만 요청(한 종목 발행이 실패해도 나머지는 계속)
  private void requestCandles(List<Asset> assets, LocalDate from, LocalDate to) {
    for (Asset asset : assets) {
      try {
        assetEventPort.publishAssetCreated(asset, true, from, to, false);
      } catch (Exception e) {
        log.warn("[종목목록] 일봉 수집 요청 실패: symbol={}, error={}", asset.getSymbol(), e.getMessage());
      }
    }
  }

  private void recollectNoCandles(List<Asset> withoutCandles, LocalDate from, LocalDate to) {
    requestCandles(withoutCandles, from, to);
    if (!withoutCandles.isEmpty()) {
      log.info("[일봉끊김] 목록에 있는 일봉 끊긴 종목 {}개 수집 요청", withoutCandles.size());
    }
  }

  // 목록에서 빠진 종목은 상장폐지로 내리고 이름 규칙에 걸린 종목은 폐지일 없이 비활성
  private void closeMissing(ListingReconciliation.Plan plan, int listedCount) {
    switch (plan.coverage()) {
      case PARTIAL -> log.info("[상장폐지] 상한 · 대체 목록이라 건너뛴다");
      case TOO_SHORT -> log.warn("[상장폐지] 목록 {}개가 활성 {}개의 절반 미만이라 내리지 않는다",
        listedCount, plan.activeCount());
      case FULL -> { }
    }
    List<Asset> missing = plan.missing();
    List<Asset> filtered = plan.filtered();
    if (missing.isEmpty() && filtered.isEmpty()) {
      return;
    }

    LocalDate today = LocalDate.now(clock);
    missing.forEach(a -> a.delist(today));
    filtered.forEach(a -> a.deactivate(InactiveReason.NAME_RULE));
    assetRepository.saveAll(Stream.concat(missing.stream(), filtered.stream()).toList());
    candleService.evictDividendYieldOrder();
    if (!missing.isEmpty()) {
      log.info("[상장폐지] 목록에 없는 활성 종목 {}개 내림: {}", missing.size(), symbols(missing));
    }
    if (!filtered.isEmpty()) {
      log.info("[종목목록] 보통주 · ETF 가 아닌 활성 종목 {}개 비활성: {}", filtered.size(), symbols(filtered));
    }
  }

  // 상장 목록 이름이 바뀐 기존 종목 따라 고침
  private void followRenames(List<ListingReconciliation.Rename> renames) {
    if (renames.isEmpty()) {
      return;
    }
    long renamed = renames.stream().filter(ListingReconciliation.Rename::apply).count();
    assetRepository.saveAll(renames.stream().map(ListingReconciliation.Rename::stored).toList());
    log.info("[신규종목] 목록 이름이 바뀐 종목 {}개(이름 · 유형 갱신 {}개)", renames.size(), renamed);
  }

  private static List<String> symbols(List<Asset> assets) {
    return assets.stream().map(Asset::getSymbol).toList();
  }
}
